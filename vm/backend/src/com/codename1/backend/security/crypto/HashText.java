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
package com.codename1.backend.security.crypto;

import com.codename1.backend.Base64;

/// The text encodings other frameworks store password hashes in, shared by the
/// encoders that read them.
final class HashText {
    private static final char[] HEX = {'0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b',
        'c', 'd', 'e', 'f'};

    private HashText() {
    }

    static byte[] utf8(String value) {
        try {
            return value.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException err) {
            throw new IllegalStateException("UTF-8 is required", err);
        }
    }

    static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(HEX[(b >> 4) & 0xf]).append(HEX[b & 0xf]);
        }
        return sb.toString();
    }

    static byte[] unhex(String text) {
        if ((text.length() & 1) != 0) {
            return null;
        }
        byte[] out = new byte[text.length() / 2];
        for (int iter = 0 ; iter < out.length ; iter++) {
            int high = Character.digit(text.charAt(iter * 2), 16);
            int low = Character.digit(text.charAt(iter * 2 + 1), 16);
            if (high < 0 || low < 0) {
                return null;
            }
            out[iter] = (byte) ((high << 4) | low);
        }
        return out;
    }

    /// Standard Base64 without the trailing `=`, as the PHC string format
    /// writes it.
    static String b64NoPad(byte[] data) {
        String text = Base64.encode(data);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '=') {
            end--;
        }
        return text.substring(0, end);
    }

    /// Base64 with or without its padding; null when it is not Base64.
    static byte[] b64(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(text);
        while ((sb.length() & 3) != 0) {
            sb.append('=');
        }
        return Base64.decode(sb.toString());
    }

    /// Passlib's "adapted" Base64: `.` for `+`, no padding.
    static byte[] ab64(String text) {
        return text == null ? null : b64(text.replace('.', '+'));
    }

    static String toAb64(byte[] data) {
        return b64NoPad(data).replace('+', '.');
    }

    /// A non-negative decimal number, or -1.
    static long number(String text) {
        if (text == null || text.length() == 0 || text.length() > 18) {
            return -1;
        }
        long value = 0;
        for (int iter = 0 ; iter < text.length() ; iter++) {
            char c = text.charAt(iter);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }
}
