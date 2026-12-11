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

/// A file inside a mail: an attachment, or an image the HTML shows inline.
@com.codename1.impl.SharedWithBackend
public final class MimePart {
    private final String name;
    private final String type;
    private final byte[] data;
    private final String contentId;

    /// Creates a part. The array is kept, not copied.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name, or null for an inline image
    ///
    /// - `type`: the MIME type
    ///
    /// - `data`: the content
    ///
    /// - `contentId`: the `Content-ID` the HTML refers to as `cid:...`, or
    /// null for an attachment
    public MimePart(String name, String type, byte[] data, String contentId) {
        this.name = name;
        this.type = type;
        this.data = data;
        this.contentId = contentId;
    }

    /// The file name.
    ///
    /// #### Returns
    ///
    /// the name, or null
    public String getName() {
        return name;
    }

    /// The MIME type.
    ///
    /// #### Returns
    ///
    /// the type
    public String getType() {
        return type;
    }

    /// The content. Not copied; do not modify it.
    ///
    /// #### Returns
    ///
    /// the bytes
    public byte[] getData() {
        return data;
    }

    /// The `Content-ID` of an inline image.
    ///
    /// #### Returns
    ///
    /// the id, or null
    public String getContentId() {
        return contentId;
    }
}
