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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A thread of messages: a chat with someone, a group, a channel, a mail
/// thread, an AI session.
///
/// Accounts create conversations and keep them current; an update arrives as
/// a [MessagingEvent.Type#CONVERSATION_UPDATED] event carrying the same object.
public class Conversation {
    private final String id;
    private final ConversationKind kind;
    private String title;
    private String topic;
    private String avatarUrl;
    private int unreadCount;
    private boolean muted;
    private String folderId;
    private ConversationMessage lastMessage;
    private final List<Participant> participants = new ArrayList<Participant>();

    /// Creates a conversation.
    ///
    /// #### Parameters
    ///
    /// - `id`: the service's id for it; never null
    ///
    /// - `kind`: what sort it is; never null
    ///
    /// - `title`: the name to show, or null to derive one from the participants
    public Conversation(String id, ConversationKind kind, String title) {
        if (id == null || kind == null) {
            throw new IllegalArgumentException("id and kind are required");
        }
        this.id = id;
        this.kind = kind;
        this.title = title;
    }

    /// The service's id for this conversation.
    ///
    /// #### Returns
    ///
    /// the id, never null
    public String getId() {
        return id;
    }

    /// What sort of conversation it is.
    ///
    /// #### Returns
    ///
    /// the kind, never null
    public ConversationKind getKind() {
        return kind;
    }

    /// The name to show: the title, else the other participants' names.
    ///
    /// #### Returns
    ///
    /// a title, never null
    public String getTitle() {
        if (title != null && title.length() > 0) {
            return title;
        }
        StringBuilder sb = new StringBuilder();
        for (Participant p : participants) {
            if (p.isSelf()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(p.getDisplayName());
        }
        return sb.length() == 0 ? id : sb.toString();
    }

    /// Sets the title.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title, or null
    public void setTitle(String title) {
        this.title = title;
    }

    /// The channel topic, or the subject of a mail thread.
    ///
    /// #### Returns
    ///
    /// the topic, or null
    public String getTopic() {
        return topic;
    }

    /// Sets the topic.
    ///
    /// #### Parameters
    ///
    /// - `topic`: the topic, or null
    public void setTopic(String topic) {
        this.topic = topic;
    }

    /// The URL of the conversation's own picture (a room icon).
    ///
    /// #### Returns
    ///
    /// a URL, or null
    public String getAvatarUrl() {
        return avatarUrl;
    }

    /// Sets the URL of the conversation's picture.
    ///
    /// #### Parameters
    ///
    /// - `avatarUrl`: a URL, or null
    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    /// How many messages the user has not read.
    ///
    /// #### Returns
    ///
    /// the unread count
    public int getUnreadCount() {
        return unreadCount;
    }

    /// Sets the unread count.
    ///
    /// #### Parameters
    ///
    /// - `unreadCount`: the count
    public void setUnreadCount(int unreadCount) {
        this.unreadCount = Math.max(0, unreadCount);
    }

    /// True if the user silenced notifications for this conversation.
    ///
    /// #### Returns
    ///
    /// whether it is muted
    public boolean isMuted() {
        return muted;
    }

    /// Sets whether the conversation is muted.
    ///
    /// #### Parameters
    ///
    /// - `muted`: true if muted
    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    /// The [Folder#getId()] holding this conversation, for services with folders.
    ///
    /// #### Returns
    ///
    /// a folder id, or null
    public String getFolderId() {
        return folderId;
    }

    /// Sets the folder.
    ///
    /// #### Parameters
    ///
    /// - `folderId`: a folder id, or null
    public void setFolderId(String folderId) {
        this.folderId = folderId;
    }

    /// The newest message, for a list's preview line.
    ///
    /// #### Returns
    ///
    /// the message, or null
    public ConversationMessage getLastMessage() {
        return lastMessage;
    }

    /// Sets the newest message.
    ///
    /// #### Parameters
    ///
    /// - `lastMessage`: the message, or null
    public void setLastMessage(ConversationMessage lastMessage) {
        this.lastMessage = lastMessage;
    }

    /// The people in the conversation, as far as the service lists them.
    ///
    /// #### Returns
    ///
    /// the participants, never null
    public List<Participant> getParticipants() {
        return Collections.unmodifiableList(participants);
    }

    /// Adds a participant, unless one with the same id is already here.
    ///
    /// #### Parameters
    ///
    /// - `p`: the participant
    public void addParticipant(Participant p) {
        if (p != null && !participants.contains(p)) {
            participants.add(p);
        }
    }

    /// Removes a participant.
    ///
    /// #### Parameters
    ///
    /// - `p`: the participant
    public void removeParticipant(Participant p) {
        participants.remove(p);
    }

    /// Finds a participant by id.
    ///
    /// #### Parameters
    ///
    /// - `participantId`: the id
    ///
    /// #### Returns
    ///
    /// the participant, or null
    public Participant findParticipant(String participantId) {
        for (Participant p : participants) {
            if (p.getId().equals(participantId)) {
                return p;
            }
        }
        return null;
    }
}
