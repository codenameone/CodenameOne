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
package com.codenameone.office.e2ee;

import com.codename1.util.Base64;

import java.io.UnsupportedEncodingException;

/// Text helpers for the tab-separated envelope lines.
final class Envelope {
    private Envelope() {
    }

    /// Splits a line on tabs into exactly `count` fields, or null.
    static String[] fields(String line, int count) {
        if (line == null) {
            return null;
        }
        String[] out = new String[count];
        int at = 0;
        for (int i = 0; i < count; i++) {
            int tab = line.indexOf('\t', at);
            if (i == count - 1) {
                if (tab >= 0) {
                    return null;
                }
                out[i] = line.substring(at);
            } else {
                if (tab < 0) {
                    return null;
                }
                out[i] = line.substring(at, tab);
                at = tab + 1;
            }
        }
        return out;
    }

    static byte[] b64(String s) {
        if (s == null || s.length() == 0) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9'
                    || c == '+' || c == '/' || c == '=';
            if (!ok) {
                return null;
            }
        }
        return Base64.decode(ascii(s));
    }

    static long parseLong(String s) {
        if (s == null || s.length() == 0 || s.length() > 18) {
            return -1;
        }
        long v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

    static int parseInt(String s) {
        long v = parseLong(s);
        return v < 0 || v > Integer.MAX_VALUE ? -1 : (int) v;
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString()); //NOPMD PreserveStackTrace - every platform has UTF-8
        }
    }

    static String text(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString()); //NOPMD PreserveStackTrace - every platform has UTF-8
        }
    }

    private static byte[] ascii(String s) {
        byte[] out = new byte[s.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) s.charAt(i);
        }
        return out;
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
