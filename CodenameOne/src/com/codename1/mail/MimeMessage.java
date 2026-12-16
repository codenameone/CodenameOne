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
package com.codename1.mail;

/// The content of an outgoing mail, ready for [MimeWriter]: sender,
/// recipients, subject, text and HTML bodies, attachments and inline images.
@com.codename1.impl.SharedWithBackend
public final class MimeMessage {
    private static final Address[] NO_ADDRESSES = new Address[0];
    private static final MimePart[] NO_PARTS = new MimePart[0];
    private static final String[] NO_HEADERS = new String[0];

    final Address from;
    final Address replyTo;
    final Address[] to;
    final Address[] cc;
    final String subject;
    final String text;
    final String html;
    final MimePart[] attachments;
    final MimePart[] inlines;
    final String[] headers;

    /// Creates a message. Arrays are kept, not copied; null arrays mean none.
    ///
    /// #### Parameters
    ///
    /// - `from`: the sender; never null
    ///
    /// - `replyTo`: where replies go, or null
    ///
    /// - `to`: the direct recipients
    ///
    /// - `cc`: the copied recipients. Blind copies are not written into the
    /// message; they are envelope recipients only.
    ///
    /// - `subject`: the subject, or null
    ///
    /// - `text`: the plain text body, or null
    ///
    /// - `html`: the HTML body, or null
    ///
    /// - `attachments`: the attached files
    ///
    /// - `inlines`: the images the HTML shows
    ///
    /// - `headers`: extra headers as name, value pairs
    public MimeMessage(Address from, Address replyTo, Address[] to, Address[] cc,
            String subject, String text, String html, MimePart[] attachments,
            MimePart[] inlines, String[] headers) {
        if (from == null) {
            throw new IllegalArgumentException("from is required");
        }
        this.from = from;
        this.replyTo = replyTo;
        this.to = to == null ? NO_ADDRESSES : to;
        this.cc = cc == null ? NO_ADDRESSES : cc;
        this.subject = subject;
        this.text = text;
        this.html = html;
        this.attachments = attachments == null ? NO_PARTS : attachments;
        this.inlines = inlines == null ? NO_PARTS : inlines;
        this.headers = headers == null ? NO_HEADERS : headers;
    }
}
