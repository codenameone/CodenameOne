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

/// The XML text escapes the office readers and writers share. Each method is one distinct
/// behaviour: they differ in whether `>` is escaped and in what happens to a character XML 1.0
/// cannot carry, so a caller picks the one that reproduces the bytes it always wrote.
public final class XmlText {
    private XmlText() {
    }

    /// Appends `s` escaped for XML text or a double-quoted attribute: `&`, `<`, `>` and `"`
    /// become entities, and a control character XML 1.0 cannot carry (anything below 0x20
    /// except tab, line feed and carriage return, plus U+FFFE and U+FFFF) is replaced with a
    /// space. A null `s` appends nothing.
    public static void escape(StringBuilder b, String s) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    b.append("&amp;");
                    break;
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                default:
                    if (c < 0x20 && c != '\t' && c != '\n' && c != '\r' || c == 0xfffe
                            || c == 0xffff) {
                        b.append(' ');
                    } else {
                        b.append(c);
                    }
            }
        }
    }

    /// Appends `s` with only `&`, `<`, `>` and `"` escaped; every other character, control
    /// characters included, is copied as it is. A null `s` appends nothing.
    public static void escapeMarkup(StringBuilder b, String s) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') {
                b.append("&amp;");
            } else if (c == '<') {
                b.append("&lt;");
            } else if (c == '>') {
                b.append("&gt;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
    }

    /// `v` with `&`, `<` and `"` escaped for a double-quoted attribute; `>` and everything
    /// else is copied as it is.
    public static String escapeAttr(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                b.append("&amp;");
            } else if (c == '<') {
                b.append("&lt;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// `v` with `&`, `<`, `>` and `"` escaped and every character below 0x20 (tab, line feed
    /// and carriage return too) and U+FFFE and U+FFFF dropped.
    public static String escapeDroppingControls(String v) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                s.append("&amp;");
            } else if (c == '<') {
                s.append("&lt;");
            } else if (c == '>') {
                s.append("&gt;");
            } else if (c == '"') {
                s.append("&quot;");
            } else if (c >= 0x20 && c != 0xFFFE && c != 0xFFFF) {
                s.append(c);
            }
        }
        return s.toString();
    }
}
