/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.ai.edit;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.LlmClient;
import com.codename1.ai.LocalLlmClient;
import com.codename1.ai.SystemLlmClient;
import com.codename1.ai.Tool;
import com.codename1.ai.ToolCall;
import com.codename1.ai.ToolLoop;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// Edits photos, designs and videos from plain language. The agent shows a model the
/// document (`EditSession.describe`) and the session's operations, and applies what the
/// model asks for. One request is one undoable change.
///
/// ```java
/// Image photo = Image.createImage(480, 320, 0xff3366cc);
/// EditSession session = EditSession.forImage(photo);
/// EditAgent.create(LlmClient.system())                    // on device
///         .edit(session, "crop to a square around the face and make it warmer")
///         .ready(r -> Log.p(r.getText()));
/// ```
///
/// Any `LlmClient` works. A client that accepts tools (OpenAI, Anthropic, Gemini, Ollama)
/// gets each operation as a tool and calls them in a loop (`ToolLoop`). Operating system
/// and local models do not accept tools, so they are asked for an edit script instead
/// (`EditScript`), which is parsed and run; if any line fails the errors are sent back
/// for one more try. `setMode` overrides the choice.
public final class EditAgent {
    /// Chooses tools or a script from the client.
    public static final int MODE_AUTO = 0;
    /// Always offers the operations as tools.
    public static final int MODE_TOOLS = 1;
    /// Always asks for an edit script.
    public static final int MODE_SCRIPT = 2;

    private final LlmClient client;
    private int mode = MODE_AUTO;
    private int maxRounds = 12;
    private String model;
    private String instructions;

    private EditAgent(LlmClient client) {
        this.client = client;
    }

    /// An agent driven by `client`.
    ///
    /// #### Parameters
    ///
    /// - `client`: any client, cloud or on device
    public static EditAgent create(LlmClient client) {
        if (client == null) {
            throw new IllegalArgumentException("client is required");
        }
        return new EditAgent(client);
    }

    /// Chooses how the model drives the operations.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `MODE_AUTO`, `MODE_TOOLS` or `MODE_SCRIPT`
    public EditAgent setMode(int mode) {
        this.mode = mode;
        return this;
    }

    /// The most requests one edit may send.
    ///
    /// #### Parameters
    ///
    /// - `maxRounds`: at least 1
    public EditAgent setMaxRounds(int maxRounds) {
        this.maxRounds = Math.max(1, maxRounds);
        return this;
    }

    /// The model name passed to the client, or null for its default.
    ///
    /// #### Parameters
    ///
    /// - `model`: provider model name
    public EditAgent setModel(String model) {
        this.model = model;
        return this;
    }

    /// Extra guidance added to the system prompt, such as a brand's colors.
    ///
    /// #### Parameters
    ///
    /// - `instructions`: text for the model
    public EditAgent setInstructions(String instructions) {
        this.instructions = instructions;
        return this;
    }

    /// True when this agent will use tools rather than a script.
    public boolean usesTools() {
        if (mode == MODE_TOOLS) {
            return true;
        }
        if (mode == MODE_SCRIPT) {
            return false;
        }
        return !(client instanceof SystemLlmClient) && !(client instanceof LocalLlmClient);
    }

    /// Edits `session` as `prompt` asks.
    ///
    /// #### Parameters
    ///
    /// - `session`: what to edit
    /// - `prompt`: the request, in plain language
    ///
    /// #### Returns
    ///
    /// what was done and the model's closing words
    public AsyncResource<EditResult> edit(final EditSession session, String prompt) {
        final AsyncResource<EditResult> out = new AsyncResource<EditResult>();
        final List<String> applied = new ArrayList<String>();
        final List<String> errors = new ArrayList<String>();
        session.getModel().beginGroup();
        SuccessCallback<String> finish = new SuccessCallback<String>() {
            @Override
            public void onSucess(String text) {
                session.getModel().endGroup();
                out.complete(new EditResult(text, applied, errors));
            }
        };
        SuccessCallback<Throwable> fail = new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                session.getModel().endGroup();
                out.error(t);
            }
        };
        if (usesTools()) {
            editWithTools(session, prompt, applied, errors, finish, fail);
        } else {
            editWithScript(session, prompt, applied, errors, finish, fail, 0, null);
        }
        return out;
    }

    private ChatRequest.Builder base() {
        ChatRequest.Builder b = ChatRequest.builder();
        if (model != null) {
            b.model(model);
        }
        return b;
    }

    String systemPrompt(EditSession session, boolean tools) {
        StringBuilder b = new StringBuilder();
        b.append("You edit a photo, design or video for the user. Coordinates are document units with the "
                + "origin at the top left, angles are degrees clockwise, times are milliseconds. Layers are "
                + "listed top first.\n\nThe document:\n");
        b.append(session.describe());
        if (tools) {
            b.append("\nUse the tools to make the edit, then reply with one short sentence saying what you did.");
        } else {
            b.append("\nReply ONLY with commands, one per line, in the form: name key=value key=\"text with "
                    + "spaces\". No explanation, no Markdown. The commands:\n");
            for (EditOperation op : session.getOperations()) {
                b.append(op.toScriptHelp()).append('\n');
            }
        }
        if (instructions != null) {
            b.append('\n').append(instructions);
        }
        return b.toString();
    }

    private void editWithTools(final EditSession session, String prompt, final List<String> applied,
                               final List<String> errors, final SuccessCallback<String> finish,
                               final SuccessCallback<Throwable> fail) {
        List<Tool> tools = new ArrayList<Tool>();
        for (EditOperation op : session.getOperations()) {
            tools.add(new Tool(op.getName(), op.getDescription(), op.toJsonSchema()));
        }
        ChatRequest req = base()
                .addMessage(ChatMessage.system(systemPrompt(session, true)))
                .addMessage(ChatMessage.user(prompt))
                .tools(tools)
                .build();
        ToolLoop.run(client, req, maxRounds, new ToolLoop.Executor() {
            @Override
            public AsyncResource<String> execute(ToolCall call) {
                final EditArguments args;
                try {
                    args = new EditArguments(EditJson.parseObject(call.getArgumentsJson()));
                } catch (IllegalArgumentException bad) {
                    errors.add(call.getName() + " " + call.getArgumentsJson() + " -> " + EditSession.message(bad));
                    return EditSession.done(ToolLoop.errorJson(bad));
                }
                final String line = EditScript.format(call.getName(), args.asMap());
                final AsyncResource<String> r = new AsyncResource<String>();
                session.execute(call.getName(), args).ready(new SuccessCallback<String>() {
                    @Override
                    public void onSucess(String v) {
                        if (!"list_layers".equals(call.getName())) {
                            applied.add(line);
                        }
                        r.complete("{\"result\":" + EditJson.quote(v) + "}");
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        errors.add(line + " -> " + EditSession.message(t));
                        r.complete(ToolLoop.errorJson(t));
                    }
                });
                return r;
            }
        }).ready(new SuccessCallback<ChatResponse>() {
            @Override
            public void onSucess(ChatResponse resp) {
                finish.onSucess(resp.getText());
            }
        }).except(fail);
    }

    private void editWithScript(final EditSession session, final String prompt, final List<String> applied,
                                final List<String> errors, final SuccessCallback<String> finish,
                                final SuccessCallback<Throwable> fail, final int round, String feedback) {
        ChatRequest.Builder b = base()
                .addMessage(ChatMessage.system(systemPrompt(session, false)))
                .addMessage(ChatMessage.user(prompt));
        if (feedback != null) {
            b.addMessage(ChatMessage.user(feedback));
        }
        client.chat(b.build()).ready(new SuccessCallback<ChatResponse>() {
            @Override
            public void onSucess(ChatResponse resp) {
                final String reply = resp.getText();
                final List<String> roundErrors = new ArrayList<String>();
                session.runCommands(EditScript.parse(reply), 0, applied, roundErrors, new Runnable() {
                    @Override
                    public void run() {
                        if (roundErrors.isEmpty() || round + 1 >= maxRounds || round >= 1) {
                            errors.addAll(roundErrors);
                            finish.onSucess("");
                            return;
                        }
                        StringBuilder fb = new StringBuilder("These commands failed:\n");
                        for (String e : roundErrors) {
                            fb.append(e).append('\n');
                        }
                        fb.append("The commands that succeeded are already applied. Reply only with corrected "
                                + "commands for what is still missing.");
                        editWithScript(session, prompt, applied, errors, finish, fail, round + 1, fb.toString());
                    }
                });
            }
        }).except(fail);
    }
}
