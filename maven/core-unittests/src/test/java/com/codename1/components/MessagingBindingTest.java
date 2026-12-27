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
package com.codename1.components;

import com.codename1.ai.ChatMessage;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.messaging.Capability;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Folder;
import com.codename1.messaging.MessagePage;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.Participant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class MessagingBindingTest extends UITestBase {

    static final class FakeAccount extends MessagingAccount {
        final Conversation conv = new Conversation("c", ConversationKind.DIRECT, "Ann");
        final Participant ann = new Participant("ann", "Ann");
        final List<ConversationMessage> stored = new ArrayList<ConversationMessage>();
        int sent;
        volatile boolean offline;
        int loads;
        /// When set, a load waits for it, so a test can act while one is in flight.
        volatile java.util.concurrent.CountDownLatch gate;
        /// The same for a send.
        volatile java.util.concurrent.CountDownLatch sendGate;

        FakeAccount() {
            super("fake", Capability.HISTORY, Capability.EDIT);
            for (int i = 0; i < 5; i++) {
                stored.add(msg("h" + i, "old " + i));
            }
        }

        ConversationMessage msg(String id, String text) {
            return new ConversationMessage(id, "c", ann, Direction.INCOMING, text);
        }

        @Override
        protected void doConnect() {
        }

        @Override
        protected void doDisconnect() {
        }

        @Override
        protected List<Conversation> doListConversations(Folder folder) {
            return Collections.singletonList(conv);
        }

        private static void await(java.util.concurrent.CountDownLatch g) {
            if (g != null) {
                try {
                    g.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        protected MessagePage doLoadMessages(Conversation c, String cursor, int limit) {
            loads++;
            await(gate);
            int end = cursor == null ? stored.size() : Integer.parseInt(cursor);
            int start = Math.max(0, end - limit);
            return new MessagePage(new ArrayList<ConversationMessage>(stored.subList(start, end)),
                    start > 0 ? String.valueOf(start) : null);
        }

        @Override
        protected ConversationMessage doSend(Conversation c, Draft d) throws java.io.IOException {
            await(sendGate);
            if (offline) {
                throw new java.io.IOException("offline");
            }
            ConversationMessage m = new ConversationMessage("s" + (sent++), "c", getSelf(),
                    Direction.OUTGOING, d.getText());
            m.setStatus(DeliveryStatus.SENT);
            return m;
        }

        @Override
        protected void doEdit(ConversationMessage m, String text) {
        }

        void push(ConversationMessage m) {
            fireMessageReceived(conv, m);
        }

        void pushTo(Conversation c, ConversationMessage m) {
            fireMessageReceived(c, m);
        }

        void update(ConversationMessage m) {
            fireMessageUpdated(conv, m);
        }

        void remove(ConversationMessage m) {
            fireMessageDeleted(conv, m);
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
    void loadsHistoryPagesOldestFirst() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        until(() -> v.getEntries().size() == 3);
        assertEquals("h2", v.getEntries().get(0).getId());
        assertTrue(b.hasOlder());
        b.loadOlder(3);
        until(() -> v.getEntries().size() == 5);
        assertEquals("h0", v.getEntries().get(0).getId());
        assertEquals("h4", v.getEntries().get(4).getId());
        assertFalse(b.hasOlder());
        b.unbind();
    }

    @FormTest
    void aMessageThatArrivesWhileItsPageLoadsIsShownOnce() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.gate = new java.util.concurrent.CountDownLatch(1);
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        ConversationMessage edited = a.msg("h4", "edited since");
        a.push(edited);
        until(() -> v.getEntries().size() == 1);
        a.gate.countDown();
        until(() -> v.getEntries().size() >= 3);
        assertEquals(3, v.getEntries().size());
        assertEquals("h2", v.getEntries().get(0).getId());
        assertEquals("h4", v.getEntries().get(2).getId());
        assertEquals("edited since", v.getEntries().get(2).getText());
        assertTrue(b.hasOlder());
        b.unbind();
    }

    @FormTest
    void aPageKeepsItsOrderAroundWhatIsShown() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.gate = new java.util.concurrent.CountDownLatch(1);
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        a.push(a.stored.get(3));
        a.push(a.msg("h5", "newer than the page"));
        until(() -> v.getEntries().size() == 2);
        a.gate.countDown();
        until(() -> v.getEntries().size() >= 4);
        List<String> ids = new ArrayList<String>();
        for (ChatEntry e : v.getEntries()) {
            ids.add(e.getId());
        }
        assertEquals(java.util.Arrays.asList("h2", "h3", "h4", "h5"), ids);
        b.unbind();
    }

    @FormTest
    void aPageThatIsAllShownStillLeavesOlderHistory() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.gate = new java.util.concurrent.CountDownLatch(1);
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 1);
        a.push(a.stored.get(4));
        until(() -> v.getEntries().size() == 1);
        a.gate.countDown();
        until(b::hasOlder);
        assertEquals(1, v.getEntries().size());
        v.reachedTop();
        until(() -> v.getEntries().size() == 2);
        assertEquals("h3", v.getEntries().get(0).getId());
        b.unbind();
    }

    @FormTest
    void scrollingToTheTopLoadsOlderHistory() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        until(() -> v.getEntries().size() == 3);
        v.reachedTop();
        until(() -> v.getEntries().size() == 5);
        assertEquals("h0", v.getEntries().get(0).getId());
        // The account has nothing older: reaching the top again asks for nothing.
        v.reachedTop();
        flushSerialCalls();
        assertEquals(5, v.getEntries().size());
        b.unbind();
    }

    @FormTest
    void liveEventsAddUpdateAndRemove() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.stored.clear();
        MessagingBinding.bind(v, a, a.conv);
        flushSerialCalls();
        ConversationMessage m = a.msg("x", "hello");
        a.push(m);
        until(() -> v.getEntries().size() == 1);
        m.setText("hello again");
        m.setEdited(true);
        a.update(m);
        until(() -> "hello again".equals(v.getEntries().get(0).getText()));
        a.remove(m);
        until(() -> v.getEntries().isEmpty());
        ConversationMessage other = new ConversationMessage("y", "elsewhere", a.ann,
                Direction.INCOMING, "not here");
        a.pushTo(new Conversation("elsewhere", ConversationKind.DIRECT, null), other);
        flushSerialCalls();
        assertTrue(v.getEntries().isEmpty());
    }

    @FormTest
    void sendingAddsTheSentMessage() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.stored.clear();
        MessagingBinding.bind(v, a, a.conv);
        v.getInput().setText("hi Ann");
        v.getInput().getSendButton().pressed();
        v.getInput().getSendButton().released();
        until(() -> v.getEntries().size() == 1
                && v.getEntries().get(0).getStatus() == DeliveryStatus.SENT);
        ChatEntry e = v.getEntries().get(0);
        assertEquals(Direction.OUTGOING, e.getDirection());
        assertEquals("hi Ann", e.getText());
        assertEquals("s0", e.getId());
    }

    @FormTest
    void anUnsentMessageStaysVisibleAsFailed() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.stored.clear();
        a.offline = true;
        MessagingBinding.bind(v, a, a.conv);
        v.getInput().setText("are you there");
        v.getInput().getSendButton().pressed();
        v.getInput().getSendButton().released();
        // Shown at once, before the send resolves.
        assertEquals(1, v.getEntries().size());
        assertEquals("are you there", v.getEntries().get(0).getText());
        until(() -> v.getEntries().get(0).getStatus() == DeliveryStatus.FAILED);
        assertEquals(1, v.getEntries().size());
    }

    @FormTest
    void anAnnouncedMessageGetsItsContentFromThePage() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.gate = new java.util.concurrent.CountDownLatch(1);
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        a.push(a.msg("h4", ""));
        until(() -> v.getEntries().size() == 1);
        a.gate.countDown();
        until(() -> v.getEntries().size() >= 3);
        assertEquals(3, v.getEntries().size());
        assertEquals("old 4", v.getEntries().get(2).getText());
        // Announced once the page is shown, it takes nothing away.
        a.push(a.msg("h4", ""));
        flushSerialCalls();
        assertEquals(3, v.getEntries().size());
        assertEquals("old 4", v.getEntries().get(2).getText());
        b.unbind();
    }

    @FormTest
    void whatWasSentWhileTheHistoryLoadsIsShownOnce() {
        for (int withClientId = 0; withClientId < 2; withClientId++) {
            final ChatView v = new ChatView();
            final FakeAccount a = new FakeAccount();
            a.gate = new java.util.concurrent.CountDownLatch(1);
            // Confirmed only after the echo was seen, or the confirmation tidies up instead.
            a.sendGate = new java.util.concurrent.CountDownLatch(1);
            final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
            v.getInput().setText("on my way");
            v.getInput().getSendButton().pressed();
            v.getInput().getSendButton().released();
            String clientId = v.getEntries().get(0).getId();
            // The service has it before it confirms it: in the page, then as an echo.
            ConversationMessage stored = a.msg("s0", "on my way");
            if (withClientId == 1) {
                stored.setClientId(clientId);
            }
            a.stored.add(stored);
            a.gate.countDown();
            until(() -> v.getEntries().size() >= 3);
            ConversationMessage echo = a.msg("s0", "on my way");
            echo.setClientId(clientId);
            a.push(echo);
            flushSerialCalls();
            until(() -> v.getEntries().size() == 3);
            assertEquals(1, shown(v, "on my way"));
            a.sendGate.countDown();
            until(() -> v.getEntries().get(2).getDirection() == Direction.OUTGOING);
            assertEquals(3, v.getEntries().size());
            assertEquals(1, shown(v, "on my way"));
            b.unbind();
        }
    }

    private static int shown(ChatView v, String text) {
        int count = 0;
        for (ChatEntry e : v.getEntries()) {
            if (text.equals(e.getText())) {
                count++;
            }
        }
        return count;
    }

    @FormTest
    void eventsAfterUnbindNeverReachTheView() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        a.stored.clear();
        MessagingBinding b = MessagingBinding.bind(v, a, a.conv);
        until(() -> a.loads == 1);
        flushSerialCalls();
        // Fired off the EDT, the event is queued with callSerially; unbind
        // runs before that dispatch does.
        Thread t = new Thread(() -> a.push(a.msg("late", "too late")));
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        b.unbind();
        flushSerialCalls();
        assertTrue(v.getEntries().isEmpty());
    }

    @FormTest
    void aSecondLoadWhileOneIsInFlightIsIgnored() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        // Held, or a fast worker finishes the first page before the calls
        // below, and they then rightly ask for the next one.
        a.gate = new java.util.concurrent.CountDownLatch(1);
        MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        b.loadOlder(3);
        b.loadOlder(3);
        a.gate.countDown();
        until(() -> v.getEntries().size() == 3);
        flushSerialCalls();
        assertEquals(1, a.loads);
        b.unbind();
    }

    @FormTest
    void aiHistoryIgnoresMessagingEntries() {
        ChatView v = new ChatView();
        v.addMessage(ChatMessage.user("to the model"));
        v.addMessage(new ConversationMessage("1", "c", null, Direction.INCOMING, "from Ann"));
        assertEquals(2, v.getEntries().size());
        assertEquals(1, v.getHistory().size());
        assertEquals("to the model", v.getHistory().get(0).getText());
    }

    @FormTest
    void unsupportedOperationFails() {
        FakeAccount a = new FakeAccount();
        final Throwable[] err = new Throwable[1];
        a.react(a.msg("1", "x"), "+1", true).except(t -> err[0] = t);
        until(() -> err[0] != null);
        assertTrue(err[0] instanceof UnsupportedOperationException);
    }

    @FormTest
    void aBubbleMenuOffersOnlyWhatTheAccountCanDo() {
        final ChatView v = new ChatView();
        final FakeAccount a = new FakeAccount();
        final MessagingBinding b = MessagingBinding.bind(v, a, a.conv, 3);
        until(() -> v.getEntries().size() == 3);
        com.codename1.ui.Command[] menu = v.getMessageCommands().commandsFor(v.getEntries().get(0));
        // The fake supports neither reactions nor deletion.
        assertEquals(1, menu.length);
        assertEquals("Copy", menu[0].getCommandName());
        b.unbind();
        assertNull(v.getMessageCommands(), "an unbound view offers nothing it can no longer do");
    }
}
