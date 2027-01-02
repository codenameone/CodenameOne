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
package com.codename1.impl.office;

/// Colour values as the office formats spell them: six hex digits for an `0xRRGGBB` int, and
/// the reverse for the readers.
public final class Rgb {
    private static final String UPPER = "0123456789ABCDEF";

    private Rgb() {
    }

    /// Six lowercase hex digits for the low 24 bits of `rgb`.
    public static String hex(int rgb) {
        return Integer.toHexString(0x1000000 | rgb & 0xffffff).substring(1);
    }

    /// Six uppercase hex digits for the low 24 bits of `rgb`.
    public static String hexUpper(int rgb) {
        StringBuilder b = new StringBuilder(6);
        for (int shift = 20; shift >= 0; shift -= 4) {
            b.append(UPPER.charAt((rgb >> shift) & 15));
        }
        return b.toString();
    }

    /// An `0xRRGGBB` value from exactly six hex digits, or `fallback` when `s` is null, is not
    /// six characters long or holds a character that is not a hex digit.
    public static int parse6(String s, int fallback) {
        if (s == null || s.length() != 6) {
            return fallback;
        }
        int v = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return fallback;
            }
            v = v * 16 + d;
        }
        return v;
    }

    /// The low 24 bits of one to eight hex digits (an `AARRGGBB` value loses its alpha), or
    /// `fallback` when `s` is null, empty, longer than eight characters or not all hex digits.
    public static int parseUpTo8(String s, int fallback) {
        if (s == null || s.length() == 0 || s.length() > 8) {
            return fallback;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return fallback;
            }
            v = v * 16 + d;
        }
        return v & 0xffffff;
    }
}
