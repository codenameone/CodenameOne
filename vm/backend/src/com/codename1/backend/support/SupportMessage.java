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
package com.codename1.backend.support;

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
    private final String authorName;
    private final String text;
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
}
