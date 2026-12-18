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
package com.codename1.ai;

import com.codename1.messaging.Attachment;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.messaging.Reaction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A [ChatMessage] shown as a conversation entry, so `ChatView` lays an AI turn
/// out like any other message: user turns as outgoing, assistant turns as
/// incoming, system and tool turns as system notices.
///
/// `ChatMessage` itself is shared with the backend, which has no UI types, so
/// the entry view lives here. `ChatView.addMessage(ChatMessage)` wraps for you;
/// [#getMessage()] answers the message back.
public final class ChatMessageEntry implements ChatEntry {
    private final ChatMessage message;

    /// Wraps `message`.
    ///
    /// #### Parameters
    ///
    /// - `message`: the message; required
    public ChatMessageEntry(ChatMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("message is required");
        }
        this.message = message;
    }

    /// The wrapped message.
    ///
    /// #### Returns
    ///
    /// the message, never null
    public ChatMessage getMessage() {
        return message;
    }

    @Override
    public String getId() {
        return null;
    }

    /// The participant named by `ChatMessage.getName()`, if the provider set one.
    @Override
    public Participant getSender() {
        String name = message.getName();
        return name == null ? null : new Participant(name, name);
    }

    @Override
    public Direction getDirection() {
        if (message.getRole() == Role.USER) {
            return Direction.OUTGOING;
        }
        if (message.getRole() == Role.ASSISTANT) {
            return Direction.INCOMING;
        }
        return Direction.SYSTEM;
    }

    @Override
    public String getText() {
        return message.getText();
    }

    /// The image parts, as attachments.
    @Override
    public List<Attachment> getAttachments() {
        List<Attachment> out = new ArrayList<Attachment>();
        for (MessagePart p : message.getParts()) {
            if (p instanceof ImagePart) {
                ImagePart ip = (ImagePart) p;
                if (ip.isUrl()) {
                    out.add(new Attachment(null, "image/*", -1, ip.getUrl()));
                } else {
                    out.add(new Attachment(null, ip.getMimeType(), ip.getData()));
                }
            }
        }
        return out;
    }

    @Override
    public long getTimestamp() {
        return message.getTimestamp();
    }

    @Override
    public DeliveryStatus getStatus() {
        return DeliveryStatus.SENT;
    }

    @Override
    public String getReplyToId() {
        return null;
    }

    @Override
    public List<Reaction> getReactions() {
        return Collections.emptyList();
    }

    @Override
    public boolean isEdited() {
        return false;
    }
}
