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
package com.codename1.ai;

/// Image content within a multimodal {@link ChatMessage}. An image is either
/// inline encoded bytes with a MIME type or a provider-accessible URL. Inline
/// bytes are copied on construction and access so later caller mutations
/// cannot change a request that already contains this part.
@com.codename1.impl.SharedWithBackend
public final class ImagePart extends MessagePart {
    private final byte[] data;
    private final String mimeType;
    private final String url;

    /// Creates an inline image part. The media type must describe the encoded
    /// bytes, for example {@code image/png} or {@code image/jpeg}; providers
    /// reject inline images without a type.
    ///
    /// @param data encoded image bytes, defensively copied
    /// @param mimeType media type such as {@code image/png}
    public ImagePart(byte[] data, String mimeType) {
        if (data == null || mimeType == null) {
            throw new IllegalArgumentException("data and mimeType are required");
        }
        this.data = copy(data);
        this.mimeType = mimeType;
        this.url = null;
    }

    /// Remote image by URL. Only HTTPS is portable across providers.
    /// Creates a remotely addressed image part.
    /// @param url provider-accessible HTTPS or data URL
    public ImagePart(String url) {
        if (url == null) {
            throw new IllegalArgumentException("url is required");
        }
        this.data = null;
        this.mimeType = null;
        this.url = url;
    }

    /// @return a defensive copy of inline bytes, or {@code null} for a URL image
    public byte[] getData() {
        return copy(data);
    }

    /// @return MIME type of inline bytes, or {@code null} for a URL image
    public String getMimeType() {
        return mimeType;
    }

    /// @return provider-accessible URL, or {@code null} for an inline image
    public String getUrl() {
        return url;
    }

    /// @return {@code true} when this part references a URL instead of bytes
    public boolean isUrl() {
        return url != null;
    }

    private static byte[] copy(byte[] value) {
        if (value == null) {
            return null;
        }
        byte[] result = new byte[value.length];
        System.arraycopy(value, 0, result, 0, value.length);
        return result;
    }
}
