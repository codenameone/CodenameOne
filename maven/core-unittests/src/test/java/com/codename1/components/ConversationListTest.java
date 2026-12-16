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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import java.util.Arrays;

class ConversationListTest extends UITestBase {
    private static Conversation conv(String id, ConversationKind kind, String sender,
            String text, long time) {
        Conversation c = new Conversation(id, kind, "Title " + id);
        Participant p = new Participant("p" + id, sender);
        c.addParticipant(p);
        ConversationMessage m = new ConversationMessage("m" + id, id, p, Direction.INCOMING, text);
        m.setTimestamp(time);
        c.setLastMessage(m);
        return c;
    }

    @FormTest
    void sortsNewestFirstAndMovesUpdatedRows() {
        ConversationList list = new ConversationList();
        Conversation a = conv("a", ConversationKind.DIRECT, "Ann", "hi", 1000);
        Conversation b = conv("b", ConversationKind.DIRECT, "Bob", "yo", 3000);
        Conversation c = conv("c", ConversationKind.DIRECT, "Cy", "hey", 2000);
        list.setConversations(Arrays.asList(a, b, c));
        assertEquals("b", list.getConversations().get(0).getId());
        assertEquals("a", list.getConversations().get(2).getId());
        assertEquals(3, list.getComponentCount());
        a.getLastMessage().setTimestamp(5000);
        list.updateConversation(a);
        assertEquals("a", list.getConversations().get(0).getId());
        assertEquals(3, list.getComponentCount());
        list.removeConversation("b");
        assertEquals(2, list.getComponentCount());
    }

    @FormTest
    void previewNamesTheSenderInGroupsOnly() {
        Conversation g = conv("g", ConversationKind.GROUP, "Ann", "line one\nline two", 1);
        assertEquals("Ann: line one", ConversationList.preview(g));
        Conversation d = conv("d", ConversationKind.DIRECT, "Ann", "hello", 1);
        assertEquals("hello", ConversationList.preview(d));
        Conversation m = conv("m", ConversationKind.MAIL_THREAD, "Ann", "\n  \nbody\nmore", 1);
        m.getLastMessage().setSubject("Quarterly report");
        assertEquals("body", ConversationList.preview(m), "a mail previews its body");
        Conversation e = conv("e", ConversationKind.MAIL_THREAD, "Ann", null, 1);
        e.getLastMessage().setSubject("Quarterly report");
        assertEquals("Quarterly report", ConversationList.preview(e), "no text: the subject");
    }

    @FormTest
    void pressingARowSelectsIt() {
        ConversationList list = new ConversationList();
        Conversation a = conv("a", ConversationKind.DIRECT, "Ann", "hi", 1000);
        list.setConversations(Arrays.asList(a));
        final Conversation[] got = new Conversation[1];
        list.addSelectionListener(e -> got[0] = list.getSelected());
        Container row = (Container) list.getComponentAt(0);
        ((Button) row.getLeadComponent()).released();
        assertSame(a, got[0]);
    }

    @FormTest
    void anEmptyListShowsItsEmptyState() {
        ConversationList list = new ConversationList();
        list.setConversations(java.util.Collections.<Conversation>emptyList());
        assertTrue(list.getComponentAt(0) instanceof EmptyState);
        com.codename1.ui.Label none = new com.codename1.ui.Label("Nothing");
        list.setEmptyState(none);
        assertSame(none, list.getComponentAt(0));
    }

    @FormTest
    void onlyUnreadRowsOfABoundListSwipeToRead() {
        MessagingBindingTest.FakeAccount account = new MessagingBindingTest.FakeAccount();
        account.connect();
        account.conv.setUnreadCount(2);
        ConversationList list = new ConversationList();
        list.bind(account, null);
        assertTrue(list.getComponentAt(0) instanceof Skeleton, "loading shows placeholders");
        long end = System.currentTimeMillis() + 5000;
        // The account answers from its worker thread.
        while (list.getConversations().isEmpty()) {
            assertTrue(System.currentTimeMillis() < end, "timed out");
            flushSerialCalls();
        }
        assertTrue(list.getComponentAt(0) instanceof com.codename1.ui.SwipeableContainer);
        account.conv.setUnreadCount(0);
        list.updateConversation(account.conv);
        assertFalse(list.getComponentAt(0) instanceof com.codename1.ui.SwipeableContainer);
        list.unbind();
        account.conv.setUnreadCount(1);
        list.updateConversation(account.conv);
        assertFalse(list.getComponentAt(0) instanceof com.codename1.ui.SwipeableContainer,
                "an unbound list has no account to mark it read with");
    }
}
