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

package com.codename1.settings.hints;

/// Turns a build hint's description into text a person reads.
///
/// The descriptions are written once, for the developer guide, in AsciiDoc. Shown as they
/// are, a row read "follows [#release] rather than" and
/// "Described in https://github.com/.../issues/1480[this issue]": markup, in a settings
/// window. This keeps the words and drops the notation. It is not an AsciiDoc renderer; it
/// handles the inline forms the catalog uses and leaves anything else as it was written.
public final class HintDescriptions {
    private HintDescriptions() {
    }

    public static String plain(String description) {
        if (description == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(description.length());
        int n = description.length();
        int i = 0;
        while (i < n) {
            char c = description.charAt(i);
            if (c == '`') {
                i++;
                continue;
            }
            if (c == '[' && i + 1 < n && description.charAt(i + 1) == '#') {
                // [#anchor] names another hint.
                int close = description.indexOf(']', i);
                if (close > i + 2) {
                    out.append(description, i + 2, close);
                    i = close + 1;
                    continue;
                }
            }
            if (c == '<' && i + 1 < n && description.charAt(i + 1) == '<') {
                // <<anchor,text>> or <<anchor>>
                int close = description.indexOf(">>", i);
                if (close > i + 2) {
                    String inner = description.substring(i + 2, close);
                    int comma = inner.indexOf(',');
                    out.append(comma >= 0 ? inner.substring(comma + 1).trim() : inner);
                    i = close + 2;
                    continue;
                }
            }
            if (c == 'h' && (description.startsWith("http://", i) || description.startsWith("https://", i))) {
                // url[text] reads as its text; a bare URL stays.
                int end = i;
                while (end < n && !isUrlEnd(description.charAt(end))) {
                    end++;
                }
                if (end < n && description.charAt(end) == '[') {
                    int close = description.indexOf(']', end);
                    if (close > end + 1) {
                        out.append(description, end + 1, close);
                        i = close + 1;
                        continue;
                    }
                }
                out.append(description, i, end);
                i = end;
                continue;
            }
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                // The catalog wraps its source lines; the window wraps to its own width.
                if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                }
                i++;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString().trim();
    }

    private static boolean isUrlEnd(char c) {
        return c == '[' || c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }
}
