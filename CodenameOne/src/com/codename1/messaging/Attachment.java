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

/// A file carried by a [ChatEntry]: a picture in a chat, a mail attachment,
/// a file shared in a channel.
///
/// The content is either held here as bytes, or named by a URL the account
/// knows how to download (see [MessagingAccount#downloadAttachment(Attachment)]).
public final class Attachment {
    private final String name;
    private final String mimeType;
    private final long size;
    private final String url;
    private final byte[] data;
    private String contentId;

    /// An attachment whose bytes are already here.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name, or null
    ///
    /// - `mimeType`: the content type, or null for `application/octet-stream`
    ///
    /// - `data`: the content; never null
    public Attachment(String name, String mimeType, byte[] data) {
        if (data == null) {
            throw new IllegalArgumentException("data is required");
        }
        this.name = name;
        this.mimeType = mimeType == null ? "application/octet-stream" : mimeType;
        this.data = data;
        this.size = data.length;
        this.url = null;
    }

    /// An attachment the service holds, downloaded on demand.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name, or null
    ///
    /// - `mimeType`: the content type, or null for `application/octet-stream`
    ///
    /// - `size`: the size in bytes, or -1 when unknown
    ///
    /// - `url`: where the account fetches it; never null
    public Attachment(String name, String mimeType, long size, String url) {
        if (url == null) {
            throw new IllegalArgumentException("url is required");
        }
        this.name = name;
        this.mimeType = mimeType == null ? "application/octet-stream" : mimeType;
        this.size = size;
        this.url = url;
        this.data = null;
    }

    /// The file name.
    ///
    /// #### Returns
    ///
    /// the name, or null
    public String getName() {
        return name;
    }

    /// The content type.
    ///
    /// #### Returns
    ///
    /// a MIME type, never null
    public String getMimeType() {
        return mimeType;
    }

    /// The size in bytes.
    ///
    /// #### Returns
    ///
    /// the size, or -1 when unknown
    public long getSize() {
        return size;
    }

    /// Where the content can be downloaded.
    ///
    /// #### Returns
    ///
    /// the URL, or null when the bytes are held here
    public String getUrl() {
        return url;
    }

    /// The content, when it is held here. The array is not copied; do not
    /// modify it.
    ///
    /// #### Returns
    ///
    /// the bytes, or null when the content is at [#getUrl()]
    public byte[] getData() {
        return data;
    }

    /// True for a picture a view can show inline.
    ///
    /// #### Returns
    ///
    /// whether the type is `image/...`
    public boolean isImage() {
        return mimeType.regionMatches(true, 0, "image/", 0, 6);
    }

    /// The MIME `Content-ID` of an inline mail part, which HTML in the message
    /// refers to as `cid:...`.
    ///
    /// #### Returns
    ///
    /// the content id, or null
    public String getContentId() {
        return contentId;
    }

    /// Sets the MIME `Content-ID`.
    ///
    /// #### Parameters
    ///
    /// - `contentId`: the id, or null
    public void setContentId(String contentId) {
        this.contentId = contentId;
    }
}
