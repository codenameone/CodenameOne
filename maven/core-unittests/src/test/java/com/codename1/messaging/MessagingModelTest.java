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

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatMessageEntry;
import com.codename1.ai.ImagePart;
import com.codename1.ai.MessagePart;
import com.codename1.ai.Role;
import com.codename1.ai.TextPart;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class MessagingModelTest {

    @Test
    void aiTurnsMapToDirections() {
        assertEquals(Direction.OUTGOING, new ChatMessageEntry(ChatMessage.user("hi")).getDirection());
        assertEquals(Direction.INCOMING, new ChatMessageEntry(ChatMessage.assistant("yo")).getDirection());
        assertEquals(Direction.SYSTEM, new ChatMessageEntry(ChatMessage.system("be nice")).getDirection());
        assertEquals(DeliveryStatus.SENT, new ChatMessageEntry(ChatMessage.user("hi")).getStatus());
        assertTrue(ChatMessage.user("hi").getTimestamp() > 0);
    }

    @Test
    void aiImagePartsBecomeAttachments() {
        byte[] png = {1, 2, 3};
        ChatMessageEntry m = new ChatMessageEntry(new ChatMessage(Role.USER, Arrays.<MessagePart>asList(
                new TextPart("look"), new ImagePart(png, "image/png"),
                new ImagePart("https://example.com/a.jpg"))));
        assertEquals(2, m.getAttachments().size());
        assertArrayEquals(png, m.getAttachments().get(0).getData());
        assertTrue(m.getAttachments().get(0).isImage());
        assertEquals("https://example.com/a.jpg", m.getAttachments().get(1).getUrl());
    }

    @Test
    void conversationTitleFallsBackToOtherParticipants() {
        Conversation c = new Conversation("c1", ConversationKind.GROUP, null);
        Participant me = new Participant("me", "Me");
        me.setSelf(true);
        c.addParticipant(me);
        c.addParticipant(new Participant("a", "Ann"));
        c.addParticipant(new Participant("b", null));
        c.addParticipant(new Participant("a", "Duplicate"));
        assertEquals("Ann, b", c.getTitle());
        assertEquals(3, c.getParticipants().size());
        c.setTitle("Team");
        assertEquals("Team", c.getTitle());
    }

    @Test
    void attachmentImageCheckIsCaseInsensitive() {
        assertTrue(new Attachment("a", "IMAGE/PNG", new byte[0]).isImage());
        assertFalse(new Attachment("a", null, new byte[0]).isImage());
    }

    @Test
    void pageReportsOlderHistory() {
        assertFalse(new MessagePage(null, null).hasOlder());
        assertTrue(new MessagePage(null, "5").hasOlder());
    }
}
