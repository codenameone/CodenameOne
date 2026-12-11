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

import com.codename1.components.ChatView;
import com.codename1.components.MessagingBinding;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Direction;
import com.codename1.util.AsyncResource;

import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class LlmAccountTest extends UITestBase {

    static final class EchoClient extends LlmClient {
        ChatRequest last;

        EchoClient() {
            super("http://localhost");
        }

        @Override
        public AsyncResource<ChatResponse> chat(ChatRequest req) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AsyncResource<ChatResponse> chatStream(ChatRequest req, StreamingListener l) {
            last = req;
            l.onContentDelta("echo: ");
            l.onContentDelta(req.getMessages().get(req.getMessages().size() - 1).getText());
            AsyncResource<ChatResponse> out = new AsyncResource<ChatResponse>();
            out.complete(null);
            return out;
        }

        @Override
        public AsyncResource<EmbeddingResponse> embed(EmbeddingRequest req) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getProvider() {
            return "echo";
        }
    }

    private void until(BooleanSupplier cond) {
        long end = System.currentTimeMillis() + 5000;
        while (!cond.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, "timed out");
            flushSerialCalls();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @FormTest
    void questionPrecedesStreamedAnswer() {
        EchoClient client = new EchoClient();
        LlmAccount account = new LlmAccount("Assistant", client, null);
        account.connect().get();
        final ChatView v = new ChatView();
        MessagingBinding.bind(v, account, account.getConversation());
        v.getInput().setText("hello");
        v.getInput().getSendButton().pressed();
        v.getInput().getSendButton().released();
        until(() -> v.getEntries().size() == 2
                && "echo: hello".equals(v.getEntries().get(1).getText()));
        List<ChatEntry> e = v.getEntries();
        assertEquals(Direction.OUTGOING, e.get(0).getDirection());
        assertEquals("hello", e.get(0).getText());
        assertEquals(Direction.INCOMING, e.get(1).getDirection());

        // The second turn carries the first exchange as history
        v.getInput().setText("again");
        v.getInput().getSendButton().pressed();
        v.getInput().getSendButton().released();
        until(() -> v.getEntries().size() == 4
                && "echo: again".equals(v.getEntries().get(3).getText()));
        assertEquals(3, client.last.getMessages().size());
        assertEquals(Role.ASSISTANT, client.last.getMessages().get(1).getRole());
        assertEquals("echo: hello", client.last.getMessages().get(1).getText());
    }
}
