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

package com.codename1.designimport;

/// Small string helpers that behave the same on every port: no locale sensitive case folding
/// (a Turkish device folds `I` to a dotless i), no regular expressions, no `String.format`.
public final class Text {
    private Text() {
    }

    /// Lower cases ASCII letters only.
    public static String lower(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                if (sb == null) {
                    sb = new StringBuilder(s.length());
                    sb.append(s, 0, i);
                }
                sb.append((char) (c + 32));
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? s : sb.toString();
    }

    static boolean isAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /// True when the lower cased name contains any of the words.
    static boolean hasWord(String lowerName, String[] words) {
        if (lowerName == null) {
            return false;
        }
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            for (int at = lowerName.indexOf(w); at >= 0; at = lowerName.indexOf(w, at + 1)) {
                // A word, not letters inside another one: "Credits" holds "edit" and is not an
                // input. It counts where a word starts, or at the end of the name, which is
                // where a lowered camel-case name puts it ("loginbutton").
                boolean starts = at == 0 || !Character.isLetter(lowerName.charAt(at - 1));
                if (starts || at + w.length() == lowerName.length()) {
                    return true;
                }
            }
        }
        return false;
    }

    /// True for the names design tools give a layer nobody named: "Rectangle 12",
    /// "Group 3", "Layer 5 copy", "Frame", a bare number.
    public static boolean isGenericName(String name) {
        if (name == null || name.trim().length() == 0) {
            return true;
        }
        String n = lower(name.trim());
        String[] generic = {"rectangle", "group", "layer", "frame", "path", "vector", "oval",
            "ellipse", "shape", "line", "copy", "mask", "combined shape", "bitmap", "image",
            "background", "bg", "text", "union", "subtract", "polygon", "star", "rect",
            // SVG element names, which is what an SVG reader names an unnamed layer.
            "svg", "g", "use", "circle", "polyline", "symbol"};
        String stripped = stripDigits(n);
        if (stripped.length() == 0) {
            return true;
        }
        for (int i = 0; i < generic.length; i++) {
            if (stripped.equals(generic[i])) {
                return true;
            }
        }
        return false;
    }

    private static String stripDigits(String n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!(c >= '0' && c <= '9')) {
                sb.append(c);
            }
        }
        String s = sb.toString().trim();
        while (s.endsWith(" copy")) {
            s = s.substring(0, s.length() - 5).trim();
        }
        return s;
    }

    /// `"sign in button"` becomes `"SignInButton"`; never empty, never starts with a digit.
    public static String pascal(String s) {
        StringBuilder sb = new StringBuilder();
        boolean up = true;
        if (s != null) {
            for (int i = 0; i < s.length() && sb.length() < 40; i++) {
                char c = s.charAt(i);
                if (isAlnum(c)) {
                    if (sb.length() == 0 && c >= '0' && c <= '9') {
                        sb.append('N');
                    }
                    if (up && c >= 'a' && c <= 'z') {
                        c = (char) (c - 32);
                    }
                    sb.append(c);
                    up = false;
                } else {
                    up = true;
                }
            }
        }
        return sb.length() == 0 ? "Item" : sb.toString();
    }

    /// `"sign in button"` becomes `"signInButton"`.
    public static String camel(String s) {
        String p = pascal(s);
        char c = p.charAt(0);
        if (c >= 'A' && c <= 'Z') {
            return (char) (c + 32) + p.substring(1);
        }
        return p;
    }

    /// A number with at most two decimals and no trailing zeros.
    public static String num(double v) {
        long r = Math.round(v * 100);
        boolean neg = r < 0;
        if (neg) {
            r = -r;
        }
        long whole = r / 100;
        long frac = r % 100;
        StringBuilder sb = new StringBuilder();
        if (neg && r != 0) {
            sb.append('-');
        }
        sb.append(whole);
        if (frac != 0) {
            sb.append('.');
            if (frac < 10) {
                sb.append('0').append(frac);
            } else if (frac % 10 == 0) {
                sb.append(frac / 10);
            } else {
                sb.append(frac);
            }
        }
        return sb.toString();
    }

    /// `#rrggbb` for an RGB or ARGB int.
    public static String hex(int rgb) {
        String digits = "0123456789abcdef";
        StringBuilder sb = new StringBuilder("#");
        for (int shift = 20; shift >= 0; shift -= 4) {
            sb.append(digits.charAt((rgb >> shift) & 0xf));
        }
        return sb.toString();
    }

    /// Escapes a string for a Java literal, keeping the source ASCII.
    public static String javaString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                // javac reads a backslash-u escape before it reads the literal, so the
                // escaped form of a line end would end the line inside the string.
                sb.append("\\r");
            } else if (c < 32 || c > 126) {
                String h = Integer.toHexString(c);
                sb.append("\\u");
                for (int k = h.length(); k < 4; k++) {
                    sb.append('0');
                }
                sb.append(h);
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /// Escapes a string for a CSS comment.
    static String cssComment(String s) {
        return s.replace("*/", "* /");
    }
}
