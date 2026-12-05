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
package com.codename1.util;

import com.codename1.ui.Display;

import java.util.ArrayList;
import java.util.List;

/// Finds web addresses, email addresses and phone numbers in plain text.
///
/// ```java
/// String message = "Write to support@example.com or call +1 555 123 4567";
/// List<Linkify.Link> links = Linkify.find(message);
/// for (Linkify.Link l : links) {
///     Log.p(l.getText() + " -> " + l.getUri());
/// }
/// ```
///
/// A web address starts with `http://`, `https://` or `www.`, matched in any
/// case. A bare domain such as `example.com` is not taken for one, so a
/// sentence that names a file is left alone. Punctuation at the end of a
/// match, such as the period ending a sentence, is not part of it. A phone
/// number is 7 to 15 digits, optionally led by `+` and broken by spaces,
/// dashes, dots or parentheses. `SpanLabel.setAutoLink(true)` makes the
/// links in a label tappable.
public final class Linkify {
    /// Web addresses.
    public static final int URL = 1;
    /// Email addresses.
    public static final int EMAIL = 2;
    /// Phone numbers.
    public static final int PHONE = 4;
    /// Every kind.
    public static final int ALL = URL | EMAIL | PHONE;

    private Linkify() {
    }

    /// A link found in a text.
    public static final class Link {
        private final int start;
        private final int end;
        private final int type;
        private final String text;

        Link(String source, int start, int end, int type) {
            this.start = start;
            this.end = end;
            this.type = type;
            this.text = source.substring(start, end);
        }

        /// Where the link starts in the text.
        public int getStart() {
            return start;
        }

        /// Where the link ends in the text, exclusive.
        public int getEnd() {
            return end;
        }

        /// `URL`, `EMAIL` or `PHONE`.
        public int getType() {
            return type;
        }

        /// The link as written in the text.
        public String getText() {
            return text;
        }

        /// The link as a URI `Display.execute` opens: the address with
        /// `https://` added when it has no scheme, `mailto:` before an email
        /// and `tel:` before the digits of a phone number.
        public String getUri() {
            if (type == EMAIL) {
                return "mailto:" + text;
            }
            if (type == PHONE) {
                StringBuilder sb = new StringBuilder("tel:");
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c == '+' || (c >= '0' && c <= '9')) {
                        sb.append(c);
                    }
                }
                return sb.toString();
            }
            if (text.regionMatches(true, 0, "www.", 0, 4)) {
                return "https://" + text;
            }
            return text;
        }

        /// Opens the link with `Display.execute`.
        public void open() {
            Display.getInstance().execute(getUri());
        }
    }

    /// Finds every kind of link in a text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to search
    ///
    /// #### Returns
    ///
    /// the links in the order they appear
    public static List<Link> find(String text) {
        return find(text, ALL);
    }

    /// Finds the links of some kinds in a text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to search
    /// - `types`: `URL`, `EMAIL` and `PHONE` or-ed together
    ///
    /// #### Returns
    ///
    /// the links in the order they appear
    public static List<Link> find(String text, int types) {
        List<Link> out = new ArrayList<Link>();
        if (text == null || text.length() == 0) {
            return out;
        }
        int n = text.length();
        int i = 0;
        while (i < n) {
            while (i < n && isSpace(text.charAt(i))) {
                i++;
            }
            int s = i;
            while (i < n && !isSpace(text.charAt(i))) {
                i++;
            }
            int e = i;
            while (s < e && isLeading(text.charAt(s))) {
                s++;
            }
            while (e > s && isTrailing(text.charAt(e - 1))) {
                e--;
            }
            if (e <= s) {
                continue;
            }
            if ((types & URL) != 0 && isWebStart(text, s)) {
                out.add(new Link(text, s, e, URL));
            } else if ((types & EMAIL) != 0 && isEmail(text, s, e)) {
                out.add(new Link(text, s, e, EMAIL));
            }
        }
        if ((types & PHONE) != 0) {
            findPhones(text, out);
        }
        return out;
    }

    private static boolean isWebStart(String t, int s) {
        return t.regionMatches(true, s, "http://", 0, 7)
                || t.regionMatches(true, s, "https://", 0, 8)
                || t.regionMatches(true, s, "www.", 0, 4);
    }

    private static boolean isEmail(String t, int s, int e) {
        int at = t.indexOf('@', s);
        if (at <= s || at >= e - 3 || t.indexOf('@', at + 1) >= 0 && t.indexOf('@', at + 1) < e) {
            return false;
        }
        for (int i = s; i < at; i++) {
            char c = t.charAt(i);
            if (!isAlnum(c) && c != '.' && c != '_' && c != '-' && c != '+' && c != '%') {
                return false;
            }
        }
        boolean dot = false;
        for (int i = at + 1; i < e; i++) {
            char c = t.charAt(i);
            if (c == '.') {
                if (i == at + 1 || t.charAt(i - 1) == '.') {
                    return false;
                }
                dot = true;
            } else if (!isAlnum(c) && c != '-') {
                return false;
            }
        }
        return dot && t.charAt(e - 1) != '.';
    }

    private static void findPhones(String t, List<Link> out) {
        int n = t.length();
        int i = 0;
        while (i < n) {
            char c = t.charAt(i);
            boolean boundary = i == 0 || !isAlnum(t.charAt(i - 1));
            if (!boundary || !(c == '+' || c == '(' || isDigit(c))) {
                i++;
                continue;
            }
            int s = i;
            int j = i;
            int digits = 0;
            int others = 0;
            if (c == '+') {
                j++;
            }
            while (j < n) {
                char d = t.charAt(j);
                if (isDigit(d)) {
                    digits++;
                } else if (d == ' ' || d == '-' || d == '(' || d == ')') {
                    others++;
                } else if (d != '.') {
                    // Dots are counted once the run is trimmed.
                    break;
                }
                j++;
            }
            int e = j;
            while (e > s && !isDigit(t.charAt(e - 1))) {
                e--;
            }
            boolean letterAfter = e < n && isAlnum(t.charAt(e)) && e == j;
            // One dot alone is a decimal number, not a phone number.
            int innerDots = 0;
            for (int k = s; k < e; k++) {
                if (t.charAt(k) == '.') {
                    innerDots++;
                }
            }
            boolean decimal = innerDots == 1 && others == 0;
            // Three dots or more is an IP address or a version; two stay legal for
            // the 555.123.4567 style. A colon right after the run means a time
            // ("2026-12-02 10:30" runs to "10"), and an ISO date is never a number.
            boolean notPhone = innerDots >= 3 || (e < n && t.charAt(e) == ':')
                    || hasIsoDate(t, s, e);
            if (digits >= 7 && digits <= 15 && !letterAfter && !decimal && !notPhone
                    && !overlaps(out, s, e)) {
                if (t.charAt(s) == '(' && t.indexOf(')', s) < 0) {
                    s++;
                }
                insert(out, new Link(t, s, e, PHONE));
            }
            i = Math.max(j, i + 1);
        }
    }

    // dddd-dd-dd (or with slashes) anywhere in [s, e)
    private static boolean hasIsoDate(String t, int s, int e) {
        for (int k = s; k + 10 <= e; k++) {
            char sep = t.charAt(k + 4);
            if ((sep == '-' || sep == '/') && t.charAt(k + 7) == sep
                    && isDigit(t.charAt(k)) && isDigit(t.charAt(k + 1))
                    && isDigit(t.charAt(k + 2)) && isDigit(t.charAt(k + 3))
                    && isDigit(t.charAt(k + 5)) && isDigit(t.charAt(k + 6))
                    && isDigit(t.charAt(k + 8)) && isDigit(t.charAt(k + 9))) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlaps(List<Link> links, int s, int e) {
        for (Link l : links) {
            if (s < l.end && e > l.start) {
                return true;
            }
        }
        return false;
    }

    private static void insert(List<Link> links, Link l) {
        int i = 0;
        while (i < links.size() && links.get(i).start < l.start) {
            i++;
        }
        links.add(i, l);
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n' || c == '\t' || c == '\r';
    }

    private static boolean isLeading(char c) {
        return c == '(' || c == '<' || c == '"' || c == '\'' || c == '[';
    }

    private static boolean isTrailing(char c) {
        return c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                || c == ')' || c == '>' || c == '"' || c == '\'' || c == ']';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAlnum(char c) {
        return isDigit(c) || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
