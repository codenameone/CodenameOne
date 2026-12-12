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
package com.codenameone.office.ai;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.LlmClient;
import com.codename1.ai.Tool;
import com.codename1.ai.ToolCall;
import com.codename1.components.ChatView;
import com.codename1.ui.CN;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.util.AsyncResource;
import com.codenameone.office.ui.DockedPanel;
import com.codenameone.office.ui.Shell;

import java.util.ArrayList;
import java.util.List;

/// The assistant panel. Each request runs a short tool loop: the model answers or
/// asks for tools, the tools run against the open file on the EDT, their results go
/// back, and that repeats up to `MAX_STEPS` times. Tool edits land in the editor's
/// model, so the user's undo reverts them like their own typing.
public final class AiPanel {
    /// How many model turns one request may take.
    public static final int MAX_STEPS = 8;
    private static final String SYSTEM_PROMPT = "You are the assistant inside Quantum Office. "
            + "Use the tools to read the open file before you answer questions about it, and to make "
            + "any change the user asks for. Keep answers short.\n\n"
            // the macro security rules ride along always: any request may end in writing a macro
            + com.codenameone.office.script.MacroGuidelines.TEXT;

    private final List<Tool> tools;
    private final List<ChatMessage> history = new ArrayList<ChatMessage>();
    private final ChatView view = new ChatView();

    /// A panel over the suite's tools.
    ///
    /// #### Parameters
    ///
    /// - `tools`: what the model may call
    public AiPanel(List<Tool> tools) {
        this.tools = tools;
        history.add(ChatMessage.system(SYSTEM_PROMPT));
        view.setOnSend(e -> {
            String text = view.getInput().getText();
            if (text == null || text.trim().length() == 0) {
                return;
            }
            view.getInput().setText("");
            ChatMessage m = ChatMessage.user(text);
            view.addMessage(m);
            history.add(m);
            step(0);
        });
    }

    /// Docks the panel beside the document in `back`, the way Keynote docks a sidebar; the
    /// document stays in view so what the assistant changes shows as it happens.
    ///
    /// #### Parameters
    ///
    /// - `back`: the document's form
    public void show(final Form back) {
        DockedPanel p = DockedPanel.open(back, "Assistant", "Ask for a change in plain words and the "
                + "assistant makes it in this file with the same commands as the menus. Ask your documents "
                + "answers from your files instead.");
        Container c = new Container(new BorderLayout());
        c.add(BorderLayout.CENTER, view);
        Button docs = Shell.button("Ask your documents", FontImage.MATERIAL_TRAVEL_EXPLORE, "Button",
                e -> askDocuments());
        c.add(BorderLayout.SOUTH, docs);
        p.setContent(c);
    }

    /// Answers the typed question from the person's files (see [DocumentAsk]) instead
    /// of the open document's tools.
    void askDocuments() {
        String q = view.getInput().getText();
        if (q == null || q.trim().length() == 0) {
            view.addMessage(ChatMessage.assistant("Type a question about your files, then choose Ask your documents."));
            return;
        }
        view.getInput().setText("");
        view.addMessage(ChatMessage.user(q));
        DocumentAsk.ask(q, (text, passages) -> CN.callSerially(
                () -> view.addMessage(ChatMessage.assistant(DocumentAsk.withSources(text, passages)))));
    }

    /// Sends a message for the user, as if typed and sent, and starts the model on it.
    ///
    /// #### Parameters
    ///
    /// - `text`: the message
    ///
    /// #### Returns
    ///
    /// this panel
    public AiPanel ask(String text) {
        ChatMessage m = ChatMessage.user(text);
        view.addMessage(m);
        history.add(m);
        step(0);
        return this;
    }

    private void step(final int n) {
        LlmClient client = AiSettings.client();
        String refused = AiSettings.policyRefusal();
        if (refused != null) {
            view.addMessage(ChatMessage.assistant(refused));
            return;
        }
        if (client == null) {
            view.addMessage(ChatMessage.assistant("No model is set up. Choose one under Assistant settings."));
            return;
        }
        ChatRequest req = ChatRequest.builder().messages(new ArrayList<ChatMessage>(history)).tools(tools).build();
        AsyncResource<ChatResponse> r = client.chat(req);
        r.ready(resp -> CN.callSerially(() -> answered(resp, n)));
        r.except(err -> CN.callSerially(() -> view.addMessage(ChatMessage.assistant("The model failed: " + err.getMessage()))));
    }

    void answered(ChatResponse resp, int n) {
        ChatMessage a = resp.getAssistantMessage();
        if (a != null) {
            history.add(a);
        }
        List<ToolCall> calls = resp.getToolCalls();
        if (calls == null || calls.isEmpty()) {
            String text = resp.getText();
            view.addMessage(ChatMessage.assistant(text == null ? "" : text));
            return;
        }
        for (ToolCall c : calls) {
            String result;
            try {
                result = c.execute(tools);
            } catch (Exception ex) { //NOPMD AvoidCatchingGenericException - a tool's failure is reported to the model, which can correct its call
                result = "{\"error\":\"" + quote(ex.getMessage()) + "\"}";
            }
            history.add(ChatMessage.toolResult(c.getId(), result));
        }
        if (n + 1 >= MAX_STEPS) {
            view.addMessage(ChatMessage.assistant("Stopped after " + MAX_STEPS + " steps."));
            return;
        }
        step(n + 1);
    }

    private static String quote(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c >= 0x20) {
                b.append(c);
            }
        }
        return b.toString();
    }
}
