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
package com.codename1.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.impl.javase.SEDatabase;
import com.codename1.orm.EntityManager;
import com.codename1.orm.session.Session;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MessageStoreTest {
    private EntityManager manager;
    private Session session;

    @BeforeEach
    void open() throws Exception {
        Class.forName("org.sqlite.JDBC");
        manager = EntityManager.open(new SEDatabase(
                java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        session = manager.openSession();
    }

    @AfterEach
    void close() throws IOException {
        session.close();
        manager.close();
    }

    /// Sends by script: an exception to throw, or null to succeed.
    static final class ScriptedAccount extends MessagingAccount {
        final List<Exception> script = new ArrayList<Exception>();
        final List<Draft> sent = new ArrayList<Draft>();
        int next;

        ScriptedAccount() {
            super("test", Capability.ATTACHMENTS);
        }

        @Override
        protected void doConnect() {
        }

        @Override
        protected void doDisconnect() {
        }

        @Override
        protected List<Conversation> doListConversations(Folder folder) {
            return new ArrayList<Conversation>();
        }

        @Override
        protected MessagePage doLoadMessages(Conversation c, String cursor, int limit) {
            return new MessagePage(new ArrayList<ConversationMessage>(), null);
        }

        @Override
        protected ConversationMessage doSend(Conversation c, Draft d) throws Exception {
            Exception e = next < script.size() ? script.get(next) : null;
            next++;
            if (e != null) {
                throw e;
            }
            sent.add(d);
            ConversationMessage m = new ConversationMessage("srv-" + sent.size(),
                    c == null ? "" : c.getId(), null, Direction.OUTGOING, d.getText());
            m.setTimestamp(5000 + sent.size());
            m.setStatus(DeliveryStatus.PENDING);
            return m;
        }
    }

    private static ConversationMessage msg(String id, String conv, long ts, String text) {
        ConversationMessage m = new ConversationMessage(id, conv,
                new Participant("ann", "Ann"), Direction.INCOMING, text);
        m.setTimestamp(ts);
        return m;
    }

    @Test
    void pagesNewestFirstWithAStableCursor() {
        MessageStore s = MessageStore.open(session, "acct");
        for (int i = 1; i <= 5; i++) {
            // Two messages share each timestamp: the key breaks the tie.
            s.save(msg("m" + i, "c1", 1000 + i / 2, "text " + i));
        }
        s.save(msg("other", "c2", 9999, "elsewhere"));
        MessagePage p1 = s.load("c1", null, 2);
        assertEquals("m4", p1.getMessages().get(0).getId());
        assertEquals("m5", p1.getMessages().get(1).getId());
        assertTrue(p1.hasOlder());
        MessagePage p2 = s.load("c1", p1.getOlderCursor(), 2);
        assertEquals("m2", p2.getMessages().get(0).getId());
        assertEquals("m3", p2.getMessages().get(1).getId());
        MessagePage p3 = s.load("c1", p2.getOlderCursor(), 2);
        assertEquals(1, p3.getMessages().size());
        assertEquals("m1", p3.getMessages().get(0).getId());
        assertNull(p3.getOlderCursor());
        assertEquals("Ann", p3.getMessages().get(0).getSender().getDisplayName());
    }

    @Test
    void savingAgainUpdatesInPlace() {
        MessageStore s = MessageStore.open(session, "acct");
        s.save(msg("m1", "c1", 10, "draft"));
        ConversationMessage edited = msg("m1", "c1", 10, "final");
        edited.setEdited(true);
        s.save(edited);
        List<ConversationMessage> all = s.load("c1", null, 10).getMessages();
        assertEquals(1, all.size());
        assertEquals("final", all.get(0).getText());
    }

    @Test
    void offlineSendThenEchoLeavesOneSentRow() {
        MessageStore s = MessageStore.open(session, "acct");
        Conversation chat = new Conversation("c1", ConversationKind.DIRECT, "Ann");
        Participant me = new Participant("me", "Me");
        me.setSelf(true);
        ConversationMessage pending = s.queue(chat, me, new Draft("On my way"));
        assertNotNull(pending.getClientId());
        assertEquals(DeliveryStatus.PENDING, s.load("c1", null, 10).getMessages().get(0)
                .getStatus());
        assertEquals(1, s.pendingCount());

        ScriptedAccount account = new ScriptedAccount();
        assertEquals(1, s.flush(account));
        assertEquals(0, s.pendingCount());
        assertEquals(pending.getClientId(), account.sent.get(0).getClientId());
        List<ConversationMessage> rows = s.load("c1", null, 10).getMessages();
        assertEquals(1, rows.size());
        assertEquals("srv-1", rows.get(0).getId());
        assertEquals(DeliveryStatus.SENT, rows.get(0).getStatus());

        // The service echoes the message back, as a sync or a push would.
        ConversationMessage echo = new ConversationMessage("srv-1", "c1", me,
                Direction.OUTGOING, "On my way");
        echo.setClientId(pending.getClientId());
        echo.setStatus(DeliveryStatus.DELIVERED);
        echo.setTimestamp(5001);
        s.save(echo);
        rows = s.load("c1", null, 10).getMessages();
        assertEquals(1, rows.size());
        assertEquals(DeliveryStatus.DELIVERED, rows.get(0).getStatus());
    }

    @Test
    void echoBeforeFlushReplacesThePendingRow() {
        MessageStore s = MessageStore.open(session, "acct");
        Conversation chat = new Conversation("c1", ConversationKind.DIRECT, "Ann");
        ConversationMessage pending = s.queue(chat, new Participant("me", "Me"),
                new Draft("hi"));
        ConversationMessage echo = new ConversationMessage("srv-9", "c1", null,
                Direction.OUTGOING, "hi");
        echo.setClientId(pending.getClientId());
        s.save(echo);
        List<ConversationMessage> rows = s.load("c1", null, 10).getMessages();
        assertEquals(1, rows.size());
        assertEquals("srv-9", rows.get(0).getId());
    }

    @Test
    void ioErrorsRetryAndRefusalsFail() {
        MessageStore s = MessageStore.open(session, "acct");
        Conversation chat = new Conversation("c1", ConversationKind.DIRECT, "Ann");
        s.queue(chat, null, new Draft("first"));
        s.queue(chat, null, new Draft("second"));
        ScriptedAccount account = new ScriptedAccount();
        account.script.add(new IOException("offline"));
        assertEquals(0, s.flush(account));
        assertEquals(2, s.pendingCount());

        account.script.add(new IllegalArgumentException("bad recipient"));
        // The first message waits out its backoff; deliver directly to check the refusal.
        List<ConversationMessage> rows = s.load("c1", null, 10).getMessages();
        Draft d = new Draft("first").setClientId(rows.get(0).getClientId());
        int outcome = callDeliver(s, account, chat, d);
        assertEquals(com.codename1.io.outbox.Outbox.REJECTED, outcome);
        assertEquals(DeliveryStatus.FAILED, s.load("c1", null, 10).getMessages().get(0)
                .getStatus());
    }

    private static int callDeliver(MessageStore s, MessagingAccount a, Conversation c, Draft d) {
        try {
            return s.deliverQueued(a, MessageStore.encode(c, d));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void draftsRoundTripWithAttachmentsAndLongText() throws IOException {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 70000; i++) {
            big.append('x');
        }
        Draft d = new Draft(big.toString()).setSubject("S").setClientId("cid")
                .addTo(new Participant("a@x", "A")).addBcc(new Participant("b@x", null))
                .addAttachment(new Attachment("f.bin", "application/octet-stream",
                        new byte[] {1, 2}))
                .addAttachment(new Attachment("r.pdf", "application/pdf", 9, "https://x/r"));
        Object[] back = MessageStore.decode(MessageStore.encode(null, d));
        assertNull(back[0]);
        Draft r = (Draft) back[1];
        assertEquals(70000, r.getText().length());
        assertEquals("cid", r.getClientId());
        assertEquals("A", r.getTo().get(0).getDisplayName());
        assertEquals("b@x", r.getBcc().get(0).getId());
        assertEquals(2, r.getAttachments().get(0).getData().length);
        assertEquals("https://x/r", r.getAttachments().get(1).getUrl());
    }

    @Test
    void searchFindsTextAndEscapesWildcards() {
        MessageStore s = MessageStore.open(session, "acct");
        s.save(msg("m1", "c1", 1, "Lunch at noon?"));
        s.save(msg("m2", "c1", 2, "100% done"));
        s.save(msg("m3", "c1", 3, "nothing"));
        assertEquals("m1", s.search("noon", 10).get(0).getId());
        assertEquals(1, s.search("100%", 10).size());
        assertEquals(0, s.search("zzz", 10).size());
        MessageStore other = MessageStore.open(session, "other-account");
        assertEquals(0, other.search("noon", 10).size());
    }
}
