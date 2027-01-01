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

/// One message in a [SupportConversation].
///
/// Ids grow monotonically within a store, so "everything after id N" is how a
/// client or a stream catches up.
public final class SupportMessage {
    /// Who wrote a message.
    public enum Author {
        /// The person being helped.
        VISITOR,
        /// The AI assistant.
        BOT,
        /// A person on the support team.
        AGENT,
        /// A notice from the system, such as "an agent joined".
        SYSTEM,
        /// An internal note between agents; never shown to the visitor.
        NOTE
    }

    private final long id;
    private final String conversationId;
    private final Author author;
    private String authorName;
    private String text;
    private final long timestamp;
    private String guardNote;

    /// A message.
    ///
    /// #### Parameters
    ///
    /// - `id`: assigned by the store
    ///
    /// - `conversationId`: the conversation
    ///
    /// - `author`: who wrote it
    ///
    /// - `authorName`: the name shown
    ///
    /// - `text`: plain text
    ///
    /// - `timestamp`: milliseconds since the epoch
    public SupportMessage(long id, String conversationId, Author author, String authorName,
            String text, long timestamp) {
        this.id = id;
        this.conversationId = conversationId;
        this.author = author;
        this.authorName = authorName == null ? "" : authorName;
        this.text = text == null ? "" : text;
        this.timestamp = timestamp;
    }

    /// Its id.
    public long getId() {
        return id;
    }

    /// The conversation.
    public String getConversationId() {
        return conversationId;
    }

    /// Who wrote it.
    public Author getAuthor() {
        return author;
    }

    /// The name shown.
    public String getAuthorName() {
        return authorName;
    }

    /// The payload of a message whose text and attachment were removed.
    static final String ERASED = "{\"type\":\"deleted\",\"deleted\":true}";

    // Leaves nothing of what a person wrote, nor a visitor's name, copied here when the
    // message was written. In this copy: the store is not told, nor an attached file deleted.
    void erase() {
        text = "";
        payload = ERASED;
        guardNote = null;
        if (author == Author.VISITOR) {
            authorName = "";
        }
    }

    boolean isErased() {
        return ERASED.equals(payload);
    }

    /// The text.
    public String getText() {
        return text;
    }

    /// When it was written.
    public long getTimestamp() {
        return timestamp;
    }

    /// True for messages the visitor sees: everything but internal notes.
    public boolean isVisibleToVisitor() {
        return author != Author.NOTE;
    }

    /// What the prompt guard reported about this message, for agents; null when
    /// it had nothing to say.
    public String getGuardNote() {
        return guardNote;
    }

    /// Sets the guard's report.
    public void setGuardNote(String note) {
        guardNote = note;
    }

    private String payload;

    /// Structured content beside the text, as a JSON object, or null for a
    /// plain message. Its `type` says what it is:
    ///
    /// - `file`: an attachment, `{"type":"file","id","name","mime","size"}`;
    ///   the text is the file name
    /// - `choices`: quick replies, `{"type":"choices","options":[...]}`; the
    ///   visitor taps one and it is sent as their message
    /// - `card`: `{"type":"card","title","body","url","button"}`
    /// - `event`: a system line, `{"type":"event","event":"joined"|...}`
    public String getPayload() {
        return payload;
    }

    /// Sets the structured content.
    public void setPayload(String json) {
        payload = json;
    }

    /// Replaces the text, for an edit or a delete; the desk records which
    /// in the payload (`edited`, the time, or `deleted`).
    public void setText(String text) {
        this.text = text == null ? "" : text;
    }

    /// When the author last edited the text, or 0.
    public long getEditedAt() {
        Object e = payloadValue("edited");
        return e instanceof Number ? ((Number) e).longValue() : 0;
    }

    /// Whether the author deleted the message. Its text and attachment are
    /// gone; only the fact that something was said remains.
    public boolean isDeleted() {
        return Boolean.TRUE.equals(payloadValue("deleted"));
    }

    private Object payloadValue(String key) {
        if (payload == null || payload.indexOf(key) < 0) {
            return null;
        }
        try {
            return com.codename1.backend.Json.parseObject(payload).get(key);
        } catch (java.io.IOException e) {
            return null;
        }
    }
}
