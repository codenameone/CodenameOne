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
package com.codename1.ai;

import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// Runs a chat with tools to completion: sends the request, executes every tool call the
/// model makes, sends the results back and repeats until the model answers without calling
/// a tool.
///
/// ```java
/// Tool weatherTool = new Tool("weather", "Current weather for a city",
///         "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}}}",
///         args -> "{\"celsius\":21}");
/// String key = "YOUR_API_KEY";
/// ChatRequest req = ChatRequest.builder()
///         .addMessage(ChatMessage.user("What is the weather in Paris?"))
///         .tools(Arrays.asList(weatherTool))
///         .build();
/// ToolLoop.run(LlmClient.anthropic(key), req, 8).ready(r -> Log.p(r.getText()));
/// ```
///
/// A tool that throws does not end the loop. Its error is sent to the model as the tool's
/// result, `{"error":"..."}`, so the model can correct the call or explain the failure.
///
/// Only clients that accept tools can drive the loop. Operating system and local models
/// (`LlmClient.system()`, `LlmClient.local(...)`) reject requests with tools.
public final class ToolLoop {

    /// Executes one tool call and answers its result, a JSON string.
    public interface Executor {
        /// Executes `call`.
        ///
        /// #### Parameters
        ///
        /// - `call`: the call the model made
        ///
        /// #### Returns
        ///
        /// the result sent back to the model
        AsyncResource<String> execute(ToolCall call);
    }

    private final LlmClient client;
    private final int maxRounds;
    private final Executor executor;
    private final AsyncResource<ChatResponse> result = new AsyncResource<ChatResponse>();
    private int rounds;

    private ToolLoop(LlmClient client, int maxRounds, Executor executor) {
        this.client = client;
        this.maxRounds = maxRounds;
        this.executor = executor;
    }

    /// Runs `req`, executing calls with the handlers of the request's tools.
    ///
    /// #### Parameters
    ///
    /// - `client`: a client that accepts tools
    /// - `req`: the conversation so far and the tools
    /// - `maxRounds`: the most requests sent before giving up, at least 1
    ///
    /// #### Returns
    ///
    /// the model's final answer
    public static AsyncResource<ChatResponse> run(LlmClient client, ChatRequest req, int maxRounds) {
        final List<Tool> tools = req.getTools();
        return run(client, req, maxRounds, new Executor() {
            @Override
            public AsyncResource<String> execute(ToolCall call) {
                AsyncResource<String> out = new AsyncResource<String>();
                try {
                    out.complete(call.execute(tools));
                } catch (Throwable t) {
                    out.complete(errorJson(t));
                }
                return out;
            }
        });
    }

    /// Runs `req`, executing calls with `executor`.
    ///
    /// #### Parameters
    ///
    /// - `client`: a client that accepts tools
    /// - `req`: the conversation so far and the tools
    /// - `maxRounds`: the most requests sent before giving up, at least 1
    /// - `executor`: runs each call
    ///
    /// #### Returns
    ///
    /// the model's final answer; an `LlmException` when the rounds run out
    public static AsyncResource<ChatResponse> run(LlmClient client, ChatRequest req, int maxRounds,
                                                  Executor executor) {
        if (client == null || req == null || executor == null) {
            throw new IllegalArgumentException("client, request and executor are required");
        }
        ToolLoop loop = new ToolLoop(client, Math.max(1, maxRounds), executor);
        loop.send(req);
        return loop.result;
    }

    /// The JSON result sent to the model for a failed call.
    ///
    /// #### Parameters
    ///
    /// - `t`: the failure
    public static String errorJson(Throwable t) {
        String msg = t.getMessage();
        if (msg == null) {
            msg = t.getClass().getName();
        }
        return "{\"error\":" + quoteJson(msg) + "}";
    }

    /// Quotes `s` as a JSON string, escapes included.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    public static String quoteJson(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        b.append("\\u");
                        for (int p = hex.length(); p < 4; p++) {
                            b.append('0');
                        }
                        b.append(hex);
                    } else {
                        b.append(c);
                    }
            }
        }
        b.append('"');
        return b.toString();
    }

    private void send(final ChatRequest req) {
        rounds++;
        client.chat(req).ready(new SuccessCallback<ChatResponse>() {
            @Override
            public void onSucess(ChatResponse resp) {
                List<ToolCall> calls = resp.getToolCalls();
                if (calls == null || calls.isEmpty()) {
                    result.complete(resp);
                    return;
                }
                if (rounds >= maxRounds) {
                    result.error(new LlmException("Tool loop gave up after " + rounds + " rounds"));
                    return;
                }
                List<ChatMessage> history = new ArrayList<ChatMessage>(req.getMessages());
                ChatMessage assistant = resp.getAssistantMessage();
                if (assistant == null || assistant.getToolCalls().isEmpty()) {
                    // The provider must see the calls it is getting results for.
                    assistant = new ChatMessage(Role.ASSISTANT,
                            assistant == null ? null : assistant.getParts(), calls, null, null);
                }
                history.add(assistant);
                runCalls(req, history, calls, 0);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                result.error(t);
            }
        });
    }

    private void runCalls(final ChatRequest req, final List<ChatMessage> history,
                          final List<ToolCall> calls, final int index) {
        if (index >= calls.size()) {
            send(req.toBuilder().messages(history).build());
            return;
        }
        final ToolCall call = calls.get(index);
        AsyncResource<String> r;
        try {
            r = executor.execute(call);
        } catch (Throwable t) {
            r = new AsyncResource<String>();
            r.complete(errorJson(t));
        }
        r.ready(new SuccessCallback<String>() {
            @Override
            public void onSucess(String json) {
                history.add(ChatMessage.toolResult(call.getId(), json == null ? "null" : json));
                runCalls(req, history, calls, index + 1);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                history.add(ChatMessage.toolResult(call.getId(), errorJson(t)));
                runCalls(req, history, calls, index + 1);
            }
        });
    }
}
