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

/// What the user wants to send. Chat services read the text and attachments;
/// mail reads the subject, recipients and HTML as well.
public final class Draft {
    private String text = "";
    private String html;
    private String subject;
    private String replyToId;
    private String threadId;
    private String clientId;
    private final List<Attachment> attachments = new ArrayList<Attachment>();
    private final List<Participant> to = new ArrayList<Participant>();
    private final List<Participant> cc = new ArrayList<Participant>();
    private final List<Participant> bcc = new ArrayList<Participant>();

    /// An empty draft.
    public Draft() {
    }

    /// A draft holding `text`.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    public Draft(String text) {
        setText(text);
    }

    /// The plain text.
    ///
    /// #### Returns
    ///
    /// the text, never null
    public String getText() {
        return text;
    }

    /// Sets the plain text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft setText(String text) {
        this.text = text == null ? "" : text;
        return this;
    }

    /// The HTML body, for mail.
    ///
    /// #### Returns
    ///
    /// the HTML, or null
    public String getHtml() {
        return html;
    }

    /// Sets the HTML body. Mail sends it with the text as the plain alternative.
    ///
    /// #### Parameters
    ///
    /// - `html`: the HTML, or null
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft setHtml(String html) {
        this.html = html;
        return this;
    }

    /// The subject, for mail.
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
    /// - `subject`: the subject
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft setSubject(String subject) {
        this.subject = subject;
        return this;
    }

    /// The message being answered.
    ///
    /// #### Returns
    ///
    /// a message id, or null
    public String getReplyToId() {
        return replyToId;
    }

    /// Makes this a reply to a message.
    ///
    /// #### Parameters
    ///
    /// - `replyToId`: the message id
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft setReplyToId(String replyToId) {
        this.replyToId = replyToId;
        return this;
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
    public Draft setClientId(String clientId) {
        this.clientId = clientId;
        return this;
    }

    /// The thread to post into, for services with threads.
    ///
    /// #### Returns
    ///
    /// a thread id, or null
    public String getThreadId() {
        return threadId;
    }

    /// Sets the thread to post into.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread id
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft setThreadId(String threadId) {
        this.threadId = threadId;
        return this;
    }

    /// The files to send.
    ///
    /// #### Returns
    ///
    /// the attachments, never null
    public List<Attachment> getAttachments() {
        return Collections.unmodifiableList(attachments);
    }

    /// Adds a file to send.
    ///
    /// #### Parameters
    ///
    /// - `a`: the attachment
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft addAttachment(Attachment a) {
        if (a != null) {
            attachments.add(a);
        }
        return this;
    }

    /// The direct recipients, for mail.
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
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft addTo(Participant p) {
        if (p != null) {
            to.add(p);
        }
        return this;
    }

    /// The copied recipients, for mail.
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
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft addCc(Participant p) {
        if (p != null) {
            cc.add(p);
        }
        return this;
    }

    /// The blind-copied recipients, for mail.
    ///
    /// #### Returns
    ///
    /// the `Bcc` list, never null
    public List<Participant> getBcc() {
        return Collections.unmodifiableList(bcc);
    }

    /// Adds a blind-copied recipient.
    ///
    /// #### Parameters
    ///
    /// - `p`: the recipient
    ///
    /// #### Returns
    ///
    /// this draft
    public Draft addBcc(Participant p) {
        if (p != null) {
            bcc.add(p);
        }
        return this;
    }
}
