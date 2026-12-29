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
package com.codename1.impl;

/// The encodings this class library converts in Java, because the natives do
/// not know them on every platform: UTF-16BE and windows-1252. Malformed input
/// and unmappable characters are replaced as the JDK replaces them.
public final class JavaCharsets {
    private static final String UTF_16BE = "UTF-16BE";
    private static final String WINDOWS_1252 = "windows-1252";
    private static final char REPLACEMENT = '\ufffd';

    /// What 0x80 to 0x9F are in windows-1252; the rest is ISO-8859-1.
    private static final String HIGH = "\u20ac\ufffd\u201a\u0192\u201e\u2026\u2020\u2021"
            + "\u02c6\u2030\u0160\u2039\u0152\ufffd\u017d\ufffd"
            + "\ufffd\u2018\u2019\u201c\u201d\u2022\u2013\u2014"
            + "\u02dc\u2122\u0161\u203a\u0153\ufffd\u017e\u0178";

    private JavaCharsets() {
    }

    /// Whether `encoding`, a canonical name, is one of these.
    public static boolean handles(String encoding) {
        return UTF_16BE.equals(encoding) || WINDOWS_1252.equals(encoding);
    }

    /// Decodes with an encoding [#handles] accepts.
    public static char[] decode(byte[] bytes, int offset, int length, String encoding) {
        if (WINDOWS_1252.equals(encoding)) {
            char[] out = new char[length];
            for (int i = 0; i < length; i++) {
                int b = bytes[offset + i] & 0xff;
                out[i] = b >= 0x80 && b < 0xa0 ? HIGH.charAt(b - 0x80) : (char) b;
            }
            return out;
        }
        char[] out = new char[(length + 1) / 2];
        int count = 0;
        int end = offset + length;
        int i = offset;
        while (i + 1 < end) {
            char c = unit(bytes, i);
            i += 2;
            if (Character.isHighSurrogate(c)) {
                // One replacement for the pair that is not one, or for all that
                // is left when the input ends inside it.
                if (i + 1 >= end) {
                    out[count++] = REPLACEMENT;
                    i = end;
                    break;
                }
                char low = unit(bytes, i);
                i += 2;
                if (Character.isLowSurrogate(low)) {
                    out[count++] = c;
                    out[count++] = low;
                } else {
                    out[count++] = REPLACEMENT;
                }
            } else {
                out[count++] = Character.isLowSurrogate(c) ? REPLACEMENT : c;
            }
        }
        if (i < end) {
            out[count++] = REPLACEMENT;
        }
        if (count == out.length) {
            return out;
        }
        char[] exact = new char[count];
        System.arraycopy(out, 0, exact, 0, count);
        return exact;
    }

    private static char unit(byte[] bytes, int at) {
        return (char) ((bytes[at] & 0xff) << 8 | bytes[at + 1] & 0xff);
    }

    /// Encodes with an encoding [#handles] accepts.
    public static byte[] encode(String text, String encoding) {
        boolean wide = UTF_16BE.equals(encoding);
        int length = text.length();
        byte[] out = new byte[wide ? length * 2 : length];
        int count = 0;
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            boolean pair = Character.isHighSurrogate(c) && i + 1 < length
                    && Character.isLowSurrogate(text.charAt(i + 1));
            if (wide) {
                if (!pair && (Character.isHighSurrogate(c) || Character.isLowSurrogate(c))) {
                    c = REPLACEMENT;
                }
                out[count++] = (byte) (c >> 8);
                out[count++] = (byte) c;
                if (pair) {
                    i++;
                    c = text.charAt(i);
                    out[count++] = (byte) (c >> 8);
                    out[count++] = (byte) c;
                }
                continue;
            }
            if (pair) {
                i++;
            }
            out[count++] = (byte) narrow(c);
        }
        if (count == out.length) {
            return out;
        }
        byte[] exact = new byte[count];
        System.arraycopy(out, 0, exact, 0, count);
        return exact;
    }

    private static int narrow(char c) {
        if (c < 0x80 || c >= 0xa0 && c <= 0xff) {
            return c;
        }
        int at = c == REPLACEMENT ? -1 : HIGH.indexOf(c);
        return at < 0 ? '?' : at + 0x80;
    }
}
