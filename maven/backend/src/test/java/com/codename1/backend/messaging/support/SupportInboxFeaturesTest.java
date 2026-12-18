/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.messaging.support;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The inbox features agents use: assignment, snooze, tags, priority,
/// views, the assistant switch, drafts, typing, files and rich messages.
class SupportInboxFeaturesTest {
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable r) {
            r.run();
        }
    };

    private static SupportService desk() {
        return new SupportService(new InMemorySupportStore()).setExecutor(DIRECT);
    }

    private static SupportService aiDesk() {
        SupportDeskTest.Scripted model = new SupportDeskTest.Scripted();
        return desk().setAssistant(new SupportAi(model, "You support Acme."));
    }

    private static SupportMessage last(SupportService d, SupportConversation c) {
        List<SupportMessage> all = d.agentMessages(c, 0);
        return all.get(all.size() - 1);
    }

    @Test
    void assignmentIsAnInternalEventAndFeedsTheViews() {
        SupportService d = desk();
        SupportConversation a = d.start("v1", "Ada", null, "web");
        SupportConversation b = d.start("v2", "Alan", null, "app");
        d.assign(a, "Dana", "Sam");
        SupportMessage ev = last(d, a);
        assertEquals(SupportMessage.Author.NOTE, ev.getAuthor());
        assertTrue(ev.getText().contains("Assigned to Dana by Sam"), ev.getText());
        assertFalse(d.visitorMessages(a, 0).contains(ev), "visitors never see internal events");
        assertEquals(Collections.singletonList(a), d.inbox(SupportService.View.MINE, "Dana", null, 50));
        assertEquals(Collections.singletonList(b), d.inbox(SupportService.View.UNASSIGNED, "Dana", null, 50));
        d.assign(a, null, "Dana");
        assertNull(a.getAssignedAgent());
        assertEquals(2, d.inbox(SupportService.View.UNASSIGNED, "Dana", null, 50).size());
    }

    @Test
    void snoozeHidesFromOpenAndAVisitorMessageWakesIt() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        d.snooze(c, System.currentTimeMillis() + 3600000L, "Dana");
        assertTrue(d.inbox(SupportService.View.OPEN, "Dana", null, 50).isEmpty());
        assertEquals(1, d.inbox(SupportService.View.SNOOZED, "Dana", null, 50).size());
        d.visitorMessage(c, "still there?");
        assertEquals(0, c.getSnoozedUntil());
        assertEquals(1, d.inbox(SupportService.View.OPEN, "Dana", null, 50).size());
    }

    @Test
    void tagsAreBoundedAndDeduplicatedIgnoringCase() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        d.tag(c, "Billing", true);
        d.tag(c, "billing", true);
        assertEquals(Collections.singletonList("Billing"), c.getTags());
        for (int i = 0; i < 40; i++) {
            d.tag(c, "t" + i, true);
        }
        assertTrue(c.getTags().size() <= SupportConversation.MAX_TAGS);
        d.tag(c, "BILLING", false);
        assertFalse(c.getTags().contains("Billing"));
        d.setPriority(c, "urgent");
        assertEquals("urgent", c.getPriority());
        d.setPriority(c, "whatever");
        assertNull(c.getPriority());
    }

    @Test
    void searchMatchesNameEmailAndMessages() {
        SupportService d = desk();
        SupportConversation a = d.start("v1", "Ada", "ada@example.com", "web");
        SupportConversation b = d.start("v2", "Alan", null, "app");
        d.visitorMessage(b, "my invoice is wrong");
        assertEquals(Collections.singletonList(a), d.inbox(SupportService.View.ALL, "Dana", "ada@", 50));
        assertEquals(Collections.singletonList(b), d.inbox(SupportService.View.ALL, "Dana", "INVOICE", 50));
    }

    @Test
    void assistantSwitchesGlobalAndPerConversation() {
        SupportService d = aiDesk();
        SupportConversation c = d.start("v1", "Ada", null, "app");
        assertTrue(d.assistantAnswers(c));
        d.pauseAssistant(c, "Dana");
        assertFalse(d.assistantAnswers(c));
        d.returnToAssistant(c);
        assertTrue(d.assistantAnswers(c));
        d.setAssistantEnabled(false);
        assertFalse(d.assistantAnswers(c));
        SupportConversation n = d.start("v2", "Alan", null, "app");
        assertEquals(SupportMessage.Author.AGENT, d.visitorMessages(n, 0).get(0).getAuthor(),
                "with the assistant off the greeting comes from the team");
    }

    @Test
    void anAgentReplyPausesTheAssistant() {
        SupportService d = aiDesk();
        SupportConversation c = d.start("v1", "Ada", null, "app");
        d.agentMessage(c, "Dana", "Hi, Dana here.", false);
        assertFalse(d.assistantAnswers(c));
    }

    @Test
    void draftsAreLiveNotStoredAndClearedBySending() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        int before = d.agentMessages(c, 0).size();
        d.visitorTyping(c, "my notes are gon");
        assertEquals("my notes are gon", d.visitorDraft(c));
        assertEquals(before, d.agentMessages(c, 0).size(), "a draft is never a message");
        d.visitorMessage(c, "my notes are gone");
        assertNull(d.visitorDraft(c));
        d.agentTyping(c, "Dana", true);
        assertEquals("Dana", d.agentTypingName(c, true));
        d.setShowAgentTyping(false);
        assertNull(d.agentTypingName(c, true), "hidden from visitors when turned off");
        assertEquals("Dana", d.agentTypingName(c, false));
    }

    @Test
    void filesAreSniffedCappedAndScopedToTheirConversation() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        SupportConversation other = d.start("v2", "Alan", null, "web");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0};
        SupportMessage m = d.attach(c, SupportMessage.Author.VISITOR, null, "../../etc/shot.html", png);
        assertTrue(m.getPayload().contains("\"mime\":\"image/png\""), m.getPayload());
        String id = m.getPayload().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        SupportFile f = d.file(c, id);
        assertNotNull(f);
        assertFalse(f.getName().contains("/"), f.getName());
        assertNull(d.file(other, id), "another conversation cannot read it");
        SupportMessage html = d.attach(c, SupportMessage.Author.VISITOR, null, "x.html",
                "<script>alert(1)</script>".getBytes());
        assertTrue(html.getPayload().contains("application/octet-stream"), "never served as html");
        assertThrows(IllegalArgumentException.class,
                () -> d.attach(c, SupportMessage.Author.VISITOR, null, "big", new byte[SupportService.MAX_FILE_BYTES + 1]));
    }

    @Test
    void choicesAndCardsAreValidated() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        SupportMessage m = d.agentChoices(c, "Dana", "Which device?", Arrays.asList("iPhone", "", "Mac"));
        assertTrue(m.getPayload().contains("\"options\":[\"iPhone\",\"Mac\"]"), m.getPayload());
        assertThrows(IllegalArgumentException.class,
                () -> d.agentCard(c, "Dana", "Guide", "", "javascript:alert(1)", "Open"));
        SupportMessage card = d.agentCard(c, "Dana", "Guide", "Read it", "https://example.com/g", "Open");
        assertTrue(card.getPayload().contains("\"type\":\"card\""));
    }

    @Test
    void contextIsKeptAndBounded() {
        SupportService d = desk();
        Map<String, String> ctx = new HashMap<String, String>();
        ctx.put("page", "https://acme.example/pricing");
        for (int i = 0; i < 100; i++) {
            ctx.put("k" + i, "v");
        }
        SupportConversation c = d.start("v1", "Ada", null, "web", ctx);
        assertTrue(c.getContext().size() <= SupportConversation.MAX_CONTEXT);
        SupportConversation again = d.start("v1", "Ada", null, "web");
        assertTrue(d.visitorHistory(again, 10).contains(c) || again == c);
    }

    @Test
    void filesPerConversationAreCapped() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        byte[] b = {1, 2, 3};
        for (int i = 0; i < SupportService.MAX_FILES_PER_CONVERSATION; i++) {
            d.attach(c, SupportMessage.Author.VISITOR, null, "f" + i, b);
        }
        assertThrows(IllegalArgumentException.class,
                () -> d.attach(c, SupportMessage.Author.VISITOR, null, "one more", b));
    }

    @Test
    void visitorPollingDoesNotUndoAnAgentChange() {
        SupportService d = desk();
        SupportConversation c = d.start("v1", "Ada", null, "web");
        // a stream holds its own copy; the agent changes the stored one
        SupportConversation held = new SupportConversation(c.getId(), c.getVisitorId(), c.getChannel(),
                c.getCreatedAt());
        d.assign(c, "Dana", "Sam");
        d.visitorMessages(held, 0);
        assertEquals("Dana", d.get(c.getId()).getAssignedAgent());
    }
}
