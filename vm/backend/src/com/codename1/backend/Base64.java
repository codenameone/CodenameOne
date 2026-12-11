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
package com.codename1.backend;

/// Standard base64 (RFC 4648 section 4), with padding.
///
/// Not [Base64Url]: that one is the URL-safe alphabet with the padding
/// stripped, because that is what JWT specifies. These two alphabets are not
/// interchangeable, and the protocols that need this one -- SCRAM-SHA-256 in the
/// PostgreSQL handshake, and AWS request signing -- reject the other.
///
/// Decoding is strict about length and alphabet. A lenient decoder is how a
/// signature comparison ends up accepting more than one encoding of the same
/// bytes; see the note in [Base64Url].
public final class Base64 {
    private Base64() {
    }

    /// Encodes with padding.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes, or null
    ///
    /// #### Returns
    ///
    /// the text, or null for null
    public static String encode(byte[] data) {
        return com.codename1.impl.backend.StrictBase64.encode(data);
    }

    /// Decodes strictly.
    ///
    /// #### Parameters
    ///
    /// - `value`: the text
    ///
    /// #### Returns
    ///
    /// the bytes, or null when the input is not valid base64
    public static byte[] decode(String value) {
        return com.codename1.impl.backend.StrictBase64.decode(value);
    }
}
