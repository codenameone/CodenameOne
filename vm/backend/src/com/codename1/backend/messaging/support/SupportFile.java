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

/// A file a visitor or an agent attached to a [SupportConversation].
///
/// The bytes are kept by the [SupportStore]. The type is checked against an
/// allow-list when the file arrives, and only raster images are ever served
/// inline: anything else is sent as a download, so an uploaded HTML or SVG file
/// cannot run script in the desk's origin.
public final class SupportFile {
    private final String id;
    private final String conversationId;
    private final String name;
    private final String mime;
    private final byte[] data;
    private final long createdAt;

    /// A file.
    ///
    /// #### Parameters
    ///
    /// - `id`: an unguessable id
    ///
    /// - `conversationId`: the conversation it belongs to
    ///
    /// - `name`: the file name shown
    ///
    /// - `mime`: its checked content type
    ///
    /// - `data`: the bytes, not copied
    ///
    /// - `createdAt`: milliseconds since the epoch
    public SupportFile(String id, String conversationId, String name, String mime, byte[] data,
            long createdAt) {
        this.id = id;
        this.conversationId = conversationId;
        this.name = name;
        this.mime = mime;
        this.data = data;
        this.createdAt = createdAt;
    }

    /// Its id.
    public String getId() {
        return id;
    }

    /// The conversation it belongs to.
    public String getConversationId() {
        return conversationId;
    }

    /// The file name.
    public String getName() {
        return name;
    }

    /// The content type.
    public String getMime() {
        return mime;
    }

    /// The bytes; the array is the store's own, so do not change it.
    public byte[] getData() {
        return data;
    }

    /// When it was attached.
    public long getCreatedAt() {
        return createdAt;
    }

    /// True for the raster image types served inline.
    public boolean isImage() {
        return "image/png".equals(mime) || "image/jpeg".equals(mime) || "image/gif".equals(mime)
                || "image/webp".equals(mime);
    }
}
