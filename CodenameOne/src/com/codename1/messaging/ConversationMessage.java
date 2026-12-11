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

/// The [ChatEntry] messaging accounts produce: a chat message, a mail, a post.
///
/// Accounts build one, fill in what the service reports and hand it to the
/// app; later changes the service reports (a delivery receipt, an edit, a new
/// reaction) arrive as a [MessagingEvent] of type
/// [MessagingEvent.Type#MESSAGE_UPDATED] carrying the same object, updated.
/// The mail fields (subject, HTML body, recipients) are null for services that
/// have no such thing.
public class ConversationMessage implements ChatEntry {
    private final String id;
    private final String conversationId;
    private final Participant sender;
    private final Direction direction;
    private String text;
    private String html;
    private String subject;
    private long timestamp;
    private DeliveryStatus status = DeliveryStatus.SENT;
    private String replyToId;
    private String threadId;
    private String clientId;
    private boolean edited;
    private boolean unread;
    private boolean flagged;
    private final List<Attachment> attachments = new ArrayList<Attachment>();
    private final List<Reaction> reactions = new ArrayList<Reaction>();
    private final List<Participant> to = new ArrayList<Participant>();
    private final List<Participant> cc = new ArrayList<Participant>();

    /// Creates a message.
    ///
    /// #### Parameters
    ///
    /// - `id`: the service's id for it, or null while it is still being sent
    ///
    /// - `conversationId`: the [Conversation#getId()] it belongs to
    ///
    /// - `sender`: who wrote it, or null for a system notice
    ///
    /// - `direction`: which way it travelled; never null
    ///
    /// - `text`: the plain text, or null
    public ConversationMessage(String id, String conversationId, Participant sender,
            Direction direction, String text) {
        if (direction == null) {
            throw new IllegalArgumentException("direction is required");
        }
        this.id = id;
        this.conversationId = conversationId;
        this.sender = sender;
        this.direction = direction;
        this.text = text == null ? "" : text;
    }

    @Override
    public String getId() {
        return id;
    }

    /// The conversation this message belongs to.
    ///
    /// #### Returns
    ///
    /// the conversation id
    public String getConversationId() {
        return conversationId;
    }

    @Override
    public Participant getSender() {
        return sender;
    }

    @Override
    public Direction getDirection() {
        return direction;
    }

    @Override
    public String getText() {
        return text;
    }

    /// Replaces the plain text, as an edit does.
    ///
    /// #### Parameters
    ///
    /// - `text`: the new text, or null
    public void setText(String text) {
        this.text = text == null ? "" : text;
    }

    /// The HTML body of a mail.
    ///
    /// #### Returns
    ///
    /// the HTML, or null when the message has none
    public String getHtml() {
        return html;
    }

    /// Sets the HTML body.
    ///
    /// #### Parameters
    ///
    /// - `html`: the HTML, or null
    public void setHtml(String html) {
        this.html = html;
    }

    /// The subject of a mail, or the topic of a threaded post.
    ///
    /// #### Returns
    ///
    /// the subject, or null
    public String getSubject() {
        return subject;
    }

    /// Sets the subject.
    ///
    /// #### Parameters
    ///
    /// - `subject`: the subject, or null
    public void setSubject(String subject) {
        this.subject = subject;
    }

    @Override
    public long getTimestamp() {
        return timestamp;
    }

    /// Sets when the message was sent.
    ///
    /// #### Parameters
    ///
    /// - `timestamp`: milliseconds since the epoch
    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public DeliveryStatus getStatus() {
        return status;
    }

    /// Sets how far the message has got.
    ///
    /// #### Parameters
    ///
    /// - `status`: the status; null means [DeliveryStatus#SENT]
    public void setStatus(DeliveryStatus status) {
        this.status = status == null ? DeliveryStatus.SENT : status;
    }

    @Override
    public String getReplyToId() {
        return replyToId;
    }

    /// Sets the id of the message this one answers.
    ///
    /// #### Parameters
    ///
    /// - `replyToId`: a message id, or null
    public void setReplyToId(String replyToId) {
        this.replyToId = replyToId;
    }

    /// The id the sending device gave the message before the service had one.
    /// A provider sends it where the protocol has room (a Matrix transaction
    /// id, Slack's `client_msg_id`, an XMPP stanza id, the mail Message-ID)
    /// and sets it on the message the service echoes back, which is how
    /// [MessageStore] replaces its pending copy instead of keeping two.
    ///
    /// #### Returns
    ///
    /// the id, or null
    public String getClientId() {
        return clientId;
    }

    /// Sets [#getClientId()].
    ///
    /// #### Parameters
    ///
    /// - `clientId`: the id, or null
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /// The id of the thread this message is part of, for services with
    /// threads inside a conversation (Slack, Matrix, mail `References`).
    ///
    /// #### Returns
    ///
    /// a thread id, or null
    public String getThreadId() {
        return threadId;
    }

    /// Sets the thread id.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread, or null
    public void setThreadId(String threadId) {
        this.threadId = threadId;
    }

    @Override
    public boolean isEdited() {
        return edited;
    }

    /// Marks the message as changed after it was sent.
    ///
    /// #### Parameters
    ///
    /// - `edited`: whether it was edited
    public void setEdited(boolean edited) {
        this.edited = edited;
    }

    /// True while the signed-in user has not read this message.
    ///
    /// #### Returns
    ///
    /// whether it is unread
    public boolean isUnread() {
        return unread;
    }

    /// Sets whether the message is unread.
    ///
    /// #### Parameters
    ///
    /// - `unread`: true if unread
    public void setUnread(boolean unread) {
        this.unread = unread;
    }

    /// True if the user flagged (starred, pinned) this message.
    ///
    /// #### Returns
    ///
    /// whether it is flagged
    public boolean isFlagged() {
        return flagged;
    }

    /// Sets whether the message is flagged.
    ///
    /// #### Parameters
    ///
    /// - `flagged`: true if flagged
    public void setFlagged(boolean flagged) {
        this.flagged = flagged;
    }

    @Override
    public List<Attachment> getAttachments() {
        return Collections.unmodifiableList(attachments);
    }

    /// Adds an attachment.
    ///
    /// #### Parameters
    ///
    /// - `a`: the attachment
    public void addAttachment(Attachment a) {
        if (a != null) {
            attachments.add(a);
        }
    }

    @Override
    public List<Reaction> getReactions() {
        return Collections.unmodifiableList(reactions);
    }

    /// Replaces the reactions with the service's current list.
    ///
    /// #### Parameters
    ///
    /// - `list`: the reactions, or null for none
    public void setReactions(List<Reaction> list) {
        reactions.clear();
        if (list != null) {
            reactions.addAll(list);
        }
    }

    /// The direct recipients of a mail.
    ///
    /// #### Returns
    ///
    /// the `To` list, never null
    public List<Participant> getTo() {
        return Collections.unmodifiableList(to);
    }

    /// Adds a direct recipient.
    ///
    /// #### Parameters
    ///
    /// - `p`: the recipient
    public void addTo(Participant p) {
        if (p != null) {
            to.add(p);
        }
    }

    /// The copied recipients of a mail.
    ///
    /// #### Returns
    ///
    /// the `Cc` list, never null
    public List<Participant> getCc() {
        return Collections.unmodifiableList(cc);
    }

    /// Adds a copied recipient.
    ///
    /// #### Parameters
    ///
    /// - `p`: the recipient
    public void addCc(Participant p) {
        if (p != null) {
            cc.add(p);
        }
    }
}
