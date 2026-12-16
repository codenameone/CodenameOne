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
package com.codename1.mail.store;

/// IMAP's mailbox name encoding (RFC 3501 section 5.1.3): printable ASCII as
/// itself, `&` as `&-`, and anything else as UTF-16 in base64 with `,` for `/`,
/// between `&` and `-`.
@com.codename1.impl.SharedWithBackend
final class ModifiedUtf7 {
    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+,";

    private ModifiedUtf7() {
    }

    static String encode(String name) {
        StringBuilder out = new StringBuilder(name.length() + 8);
        int i = 0;
        while (i < name.length()) {
            char c = name.charAt(i);
            if (c == '&') {
                out.append("&-");
                i++;
            } else if (c >= 0x20 && c <= 0x7e) {
                out.append(c);
                i++;
            } else {
                int end = i;
                while (end < name.length()
                        && (name.charAt(end) < 0x20 || name.charAt(end) > 0x7e)) {
                    end++;
                }
                out.append('&');
                base64(name, i, end, out);
                out.append('-');
                i = end;
            }
        }
        return out.toString();
    }

    private static void base64(String s, int from, int to, StringBuilder out) {
        int bits = 0;
        int count = 0;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            bits = (bits << 16) | c;
            count += 16;
            while (count >= 6) {
                count -= 6;
                out.append(ALPHABET.charAt((bits >> count) & 63));
            }
            bits &= (1 << count) - 1;
        }
        if (count > 0) {
            out.append(ALPHABET.charAt((bits << (6 - count)) & 63));
        }
    }

    /// Decodes a name; a malformed shift is kept as it was written.
    static String decode(String name) {
        StringBuilder out = new StringBuilder(name.length());
        int i = 0;
        while (i < name.length()) {
            char c = name.charAt(i);
            int end = c == '&' ? name.indexOf('-', i + 1) : -1;
            if (end < 0) {
                out.append(c);
                i++;
                continue;
            }
            if (end == i + 1) {
                out.append('&');
            } else if (!decodeRun(name, i + 1, end, out)) {
                out.append(name.substring(i, end + 1));
            }
            i = end + 1;
        }
        return out.toString();
    }

    private static boolean decodeRun(String s, int from, int to, StringBuilder out) {
        int bits = 0;
        int count = 0;
        StringBuilder run = new StringBuilder();
        for (int i = from; i < to; i++) {
            int v = ALPHABET.indexOf(s.charAt(i));
            if (v < 0) {
                return false;
            }
            bits = (bits << 6) | v;
            count += 6;
            if (count >= 16) {
                count -= 16;
                run.append((char) ((bits >> count) & 0xffff));
                bits &= (1 << count) - 1;
            }
        }
        out.append(run);
        return true;
    }
}
