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
package com.codename1.messaging.providers.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.mail.MimeParser;
import com.codename1.mail.ReceivedMessage;
import com.codename1.mail.store.InMemoryMailServer;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Folder;
import com.codename1.messaging.FolderRole;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.Participant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// Two accounts mail each other through a real (in-memory) SMTP and IMAP
/// server: every byte goes through the shared SMTP and IMAP clients, MIME
/// writer and parser, as it would against a real provider.
class MailPingPongTest extends UITestBase {
    private static MailAccount account(InMemoryMailServer server, String user, String name)
            throws Exception {
        MailAccount a = new MailAccount(name, server.imap(user), server.smtp(user), user, name);
        a.setPollInterval(0);
        a.connect().get();
        a.listFolders().get();
        return a;
    }

    private static Folder inbox(MailAccount a) throws Exception {
        for (Folder f : a.listFolders().get()) {
            if ("INBOX".equals(f.getId())) {
                return f;
            }
        }
        throw new AssertionError("no inbox");
    }

    @FormTest
    void pingAndPongThreadTogether() throws Exception {
        InMemoryMailServer server = new InMemoryMailServer();
        MailAccount alice = account(server, "alice@example.com", "Alice");
        MailAccount bob = account(server, "bob@example.com", "Bob");

        ConversationMessage ping = alice.send(null, new Draft("Ping?").setSubject("Game")
                .setClientId("c1").addTo(new Participant("bob@example.com", "Bob"))).get();
        assertEquals(DeliveryStatus.SENT, ping.getStatus());
        assertEquals("c1", ping.getClientId());
        assertEquals(1, server.messages("alice@example.com", "Sent").size());

        List<Conversation> bobs = bob.listConversations(inbox(bob)).get();
        assertEquals(1, bobs.size());
        Conversation game = bobs.get(0);
        assertEquals("Game", game.getTitle());
        assertEquals(1, game.getUnreadCount());
        List<ConversationMessage> got = bob.loadMessages(game, null, 20).get().getMessages();
        assertEquals(1, got.size());
        ConversationMessage received = got.get(0);
        assertEquals("Ping?", received.getText().trim());
        assertEquals(Direction.INCOMING, received.getDirection());
        assertEquals("alice@example.com", received.getSender().getId());
        assertEquals(ping.getId(), received.getId());

        bob.markRead(game, null).get();
        assertEquals(0, bob.listConversations(inbox(bob)).get().get(0).getUnreadCount());

        bob.send(game, new Draft("Pong!").setSubject("Re: Game").setReplyToId(received.getId())
                .setThreadId(received.getThreadId())
                .addTo(new Participant("alice@example.com", "Alice"))).get();
        ReceivedMessage wire = MimeParser.parse(server.messages("alice@example.com", "INBOX").get(0));
        assertEquals(ping.getId(), wire.header("In-Reply-To").trim());

        List<Conversation> alices = alice.listConversations(inbox(alice)).get();
        assertEquals(1, alices.size());
        assertEquals("Game", alices.get(0).getTitle());
        ConversationMessage pong = alice.loadMessages(alices.get(0), null, 20).get()
                .getMessages().get(0);
        assertEquals("Pong!", pong.getText().trim());
        assertEquals(ping.getId(), pong.getReplyToId());

        alice.delete(pong).get();
        assertEquals(0, server.messages("alice@example.com", "INBOX").size());
        assertEquals(1, server.messages("alice@example.com", "Trash").size());
        assertEquals(Collections.emptyList(), server.errors());
        assertTrue(alice.listConversations(inbox(alice)).get().isEmpty());
        alice.disconnect().get();
        bob.disconnect().get();
    }

    @FormTest
    void newMailArrivesAsAnEventInItsThread() throws Exception {
        InMemoryMailServer server = new InMemoryMailServer();
        MailAccount alice = account(server, "alice@example.com", "Alice");
        MailAccount bob = account(server, "bob@example.com", "Bob");
        assertTrue(bob.listConversations(inbox(bob)).get().isEmpty());
        final List<MessagingEvent> events = new ArrayList<MessagingEvent>();
        bob.addListener(events::add);
        assertEquals(Integer.valueOf(0), bob.checkNow().get(), "nothing new yet");

        ConversationMessage ping = alice.send(null, new Draft("Ping?").setSubject("Game")
                .addTo(new Participant("bob@example.com", "Bob"))).get();
        assertEquals(Integer.valueOf(1), bob.checkNow().get());
        flushSerialCalls();
        assertEquals(1, events.size());
        MessagingEvent e = events.get(0);
        assertEquals(MessagingEvent.Type.MESSAGE_RECEIVED, e.getType());
        assertEquals("Game", e.getConversation().getTitle());
        assertEquals(1, e.getConversation().getUnreadCount());

        alice.send(null, new Draft("Again").setSubject("Re: Game").setReplyToId(ping.getId())
                .addTo(new Participant("bob@example.com", "Bob"))).get();
        assertEquals(Integer.valueOf(1), bob.checkNow().get());
        flushSerialCalls();
        assertEquals(2, events.size());
        assertEquals(e.getConversation().getId(), events.get(1).getConversation().getId(),
                "the reply joins the thread");
        assertEquals(Integer.valueOf(0), bob.checkNow().get(), "each mail is reported once");
        assertEquals(Collections.emptyList(), server.errors());
        alice.disconnect().get();
        bob.disconnect().get();
    }

    @FormTest
    void sentFolderRoleIsRecognised() throws Exception {
        InMemoryMailServer server = new InMemoryMailServer();
        MailAccount a = account(server, "a@example.com", "A");
        boolean sent = false;
        for (Folder f : a.listFolders().get()) {
            sent |= f.getRole() == FolderRole.SENT;
        }
        assertTrue(sent);
    }
}
