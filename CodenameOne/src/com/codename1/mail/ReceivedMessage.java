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
package com.codename1.mail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A mail as [MimeParser] read it: the decoded headers, the text and HTML
/// bodies and the attachments.
@com.codename1.impl.SharedWithBackend
public final class ReceivedMessage {
    private final byte[] raw;
    private final List<String[]> headers;
    private final String text;
    private final String html;
    private final List<Attachment> attachments;

    ReceivedMessage(byte[] raw, List<String[]> headers, String text, String html,
            List<Attachment> attachments) {
        this.raw = copy(raw);
        this.headers = new ArrayList<String[]>(headers);
        this.text = text;
        this.html = html;
        this.attachments = Collections.unmodifiableList(new ArrayList<Attachment>(attachments));
    }

    /// The `From` header, decoded, or null.
    ///
    /// @return the sender
    public String getFrom() {
        return header("From");
    }

    /// The `To` header, decoded, or null.
    ///
    /// @return the recipients
    public String getTo() {
        return header("To");
    }

    /// The `Cc` header, decoded, or null.
    ///
    /// @return the copied recipients
    public String getCc() {
        return header("Cc");
    }

    /// The `Subject` header, decoded, or null.
    ///
    /// @return the subject
    public String getSubject() {
        return header("Subject");
    }

    /// The `Date` header as written, or null.
    ///
    /// @return the date header
    public String getDate() {
        return header("Date");
    }

    /// The `Message-ID` header, or null.
    ///
    /// @return the message id
    public String getMessageId() {
        return header("Message-ID");
    }

    /// The first header called `name`, any case, unfolded and with encoded
    /// words decoded; null when there is none.
    ///
    /// @param name the header name
    /// @return the value, or null
    public String header(String name) {
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase(name)) {
                return h[1];
            }
        }
        return null;
    }

    /// Every header called `name`, in order.
    ///
    /// @param name the header name
    /// @return the values, empty when there is none
    public List<String> headers(String name) {
        List<String> out = new ArrayList<String>();
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase(name)) {
                out.add(h[1]);
            }
        }
        return out;
    }

    /// The plain text body, or null.
    ///
    /// @return the text
    public String getText() {
        return text;
    }

    /// The HTML body, or null.
    ///
    /// @return the HTML
    public String getHtml() {
        return html;
    }

    /// The attachments, and inline parts that are neither body.
    ///
    /// @return the attachments, never null
    public List<Attachment> getAttachments() {
        return attachments;
    }

    /// The message exactly as it was parsed.
    ///
    /// @return a copy of the raw bytes
    public byte[] getRaw() {
        return copy(raw);
    }

    static byte[] copy(byte[] b) {
        byte[] out = new byte[b.length];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    /// One attached part.
    public static final class Attachment {
        private final String filename;
        private final String contentType;
        private final String contentId;
        private final byte[] data;

        Attachment(String filename, String contentType, String contentId, byte[] data) {
            this.filename = filename;
            this.contentType = contentType;
            this.contentId = contentId;
            this.data = copy(data);
        }

        /// The file name the sender gave, or null.
        ///
        /// @return the file name
        public String getFilename() {
            return filename;
        }

        /// The media type, `image/png`, without parameters.
        ///
        /// @return the content type
        public String getContentType() {
            return contentType;
        }

        /// The `Content-ID` without its angle brackets, or null.
        ///
        /// @return the content id
        public String getContentId() {
            return contentId;
        }

        /// The decoded content.
        ///
        /// @return a copy of the bytes
        public byte[] getData() {
            return copy(data);
        }
    }
}
