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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class ChatViewMessagingTest extends UITestBase {
    private static final long DAY = 24L * 60 * 60 * 1000;
    private final Participant ann = new Participant("ann", "Ann Lee");
    private final Participant bob = new Participant("bob", "Bob");

    private ConversationMessage in(String id, Participant from, long time, String text) {
        ConversationMessage m = new ConversationMessage(id, "c", from, Direction.INCOMING, text);
        m.setTimestamp(time);
        return m;
    }

    @FormTest
    void runsFromOneSenderShareANameAndDaysAreSeparated() {
        long t = System.currentTimeMillis() - 2 * DAY;
        ChatView v = new ChatView();
        v.addMessage(in("1", ann, t, "Hi"));
        v.addMessage(in("2", ann, t + 60000, "Are you there?"));
        v.addMessage(in("3", bob, t + 120000, "Yes"));
        v.addMessage(in("4", bob, t + DAY, "Next day"));
        assertFalse(v.row(0).day.isHidden());
        assertFalse(v.row(0).sender.isHidden());
        assertTrue(v.row(1).day.isHidden());
        assertTrue(v.row(1).sender.isHidden(), "a continuation drops the name");
        assertFalse(v.row(1).avatar.isVisible(), "and the avatar, keeping its space");
        assertFalse(v.row(2).sender.isHidden(), "a new sender gets a name");
        assertFalse(v.row(3).day.isHidden(), "a new day gets a separator");
        assertEquals("Yesterday", v.row(3).day.getText());

        v.removeMessage("1");
        assertFalse(v.row(0).sender.isHidden(), "the next entry takes over the name");
        assertFalse(v.row(0).day.isHidden());
    }

    @FormTest
    void outgoingEntriesHaveNoAvatarOrName() {
        ChatView v = new ChatView();
        ConversationMessage mine = new ConversationMessage("m", "c", ann, Direction.OUTGOING, "x");
        v.addMessage(mine);
        assertNull(v.row(0).avatar);
        assertTrue(v.row(0).sender.isHidden());
    }

    @FormTest
    void repliesQuoteTheirParentEvenWhenItArrivesLater() {
        ChatView v = new ChatView();
        ConversationMessage reply = in("2", bob, 0, "Sounds good");
        reply.setReplyToId("1");
        v.addMessage(reply);
        ChatBubble b = v.row(0).bubble;
        assertTrue(text(b, "ChatBubbleQuote").startsWith("Earlier"));
        v.prependMessages(Arrays.asList(in("1", ann, 0, "Lunch at noon?")));
        assertEquals("Ann Lee: Lunch at noon?", text(v.row(1).bubble, "ChatBubbleQuote"));
    }

    @FormTest
    void quotesFollowAnEditAndARemoval() {
        ChatView v = new ChatView();
        v.addMessage(in("1", ann, 0, "Lunch at noon?"));
        ConversationMessage reply = in("2", bob, 0, "Sounds good");
        reply.setReplyToId("1");
        v.addMessage(reply);
        v.updateMessage(in("1", ann, 0, "Lunch at one?"));
        assertEquals("Ann Lee: Lunch at one?", text(v.row(1).bubble, "ChatBubbleQuote"));
        v.removeMessage("1");
        assertTrue(text(v.row(0).bubble, "ChatBubbleQuote").startsWith("Earlier"));
    }

    @FormTest
    void tappingAnAttachmentReportsIt() {
        ChatView v = new ChatView();
        ConversationMessage m = in("1", ann, 0, "");
        Attachment pdf = new Attachment("plan.pdf", "application/pdf", new byte[] {1, 2});
        m.addAttachment(pdf);
        v.addMessage(m);
        final List<Attachment> tapped = new ArrayList<Attachment>();
        v.addAttachmentListener(e -> tapped.add(v.getSelectedAttachment()));
        com.codename1.ui.Button b = find(v.row(0).bubble, "ChatAttachment");
        assertNotNull(b);
        b.released();
        assertEquals(1, tapped.size());
        assertSame(pdf, tapped.get(0));
        assertSame(m, v.getSelectedAttachmentEntry());
    }

    @FormTest
    void reachingTheTopAsksOnceForOlderHistory() {
        ChatView v = new ChatView();
        v.addMessage(in("5", ann, 0, "latest"));
        final int[] asked = new int[1];
        v.addLoadOlderListener(e -> asked[0]++);
        v.reachedTop();
        v.reachedTop();
        assertEquals(1, asked[0], "no second request while one is pending");
        v.prependMessages(Arrays.asList(in("3", ann, 0, "a"), in("4", ann, 0, "b")));
        assertEquals("3", v.getEntries().get(0).getId());
        v.reachedTop();
        assertEquals(2, asked[0]);
        v.prependMessages(new ArrayList<ConversationMessage>());
        v.reachedTop();
        assertEquals(2, asked[0], "an empty page ends the history");
    }

    @FormTest
    void maxRowsReleasesOldRowsAndRebuildsThemOnTheWayBack() {
        Form f = new Form(new BorderLayout());
        ChatView v = new ChatView();
        f.add(BorderLayout.CENTER, v);
        f.show();
        v.setMaxRows(10);
        for (int i = 0; i < 25; i++) {
            v.addMessage(in("m" + i, i % 2 == 0 ? ann : bob, 0, "message " + i));
        }
        assertEquals(25, v.getEntries().size());
        assertNull(v.row(14));
        assertNotNull(v.row(15));
        v.reachedTop();
        assertNotNull(v.row(0), "history kept in the view is rebuilt before asking for more");
        assertEquals("message 0", v.row(0).bubble.getBubbleText());
    }

    private static String text(ChatBubble b, String uiid) {
        com.codename1.ui.Label l = find(b, uiid);
        return l == null || l.isHidden() ? null : l.getText();
    }

    @SuppressWarnings("unchecked")
    private static <T extends com.codename1.ui.Component> T find(com.codename1.ui.Container c,
            String uiid) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (uiid.equals(k.getUIID())) {
                return (T) k;
            }
            if (k instanceof com.codename1.ui.Container) {
                T t = find((com.codename1.ui.Container) k, uiid);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }
}
