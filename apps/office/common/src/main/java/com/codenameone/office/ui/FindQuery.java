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
package com.codenameone.office.ui;

/// What the shared find bar looks for: the text and its options, and the one matcher every
/// editor uses, so that "match case", "whole words" and the wildcards mean the same thing in
/// a document, a sheet, a deck and a drawing.
///
/// The wildcards are `*` (any run of characters, possibly none) and `?` (any one character);
/// there is no regular expression. Case is folded as ASCII, never by locale.
public final class FindQuery {
    private final String text;
    private final boolean matchCase;
    private final boolean wholeWords;
    private final boolean wildcards;

    /// A query.
    ///
    /// #### Parameters
    ///
    /// - `text`: what to find
    /// - `matchCase`: whether case must match
    /// - `wholeWords`: whether a match must stand between word boundaries
    /// - `wildcards`: whether `*` and `?` are wildcards
    public FindQuery(String text, boolean matchCase, boolean wholeWords, boolean wildcards) {
        this.text = text == null ? "" : text;
        this.matchCase = matchCase;
        this.wholeWords = wholeWords;
        this.wildcards = wildcards;
    }

    /// The text looked for.
    ///
    /// #### Returns
    ///
    /// the text
    public String getText() {
        return text;
    }

    /// Whether there is nothing to look for.
    ///
    /// #### Returns
    ///
    /// true for an empty query
    public boolean isEmpty() {
        return text.length() == 0;
    }

    /// The first match in `s` that starts at or after `from`.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text searched
    /// - `from`: where to start
    ///
    /// #### Returns
    ///
    /// the start and end of the match, or null
    public int[] next(String s, int from) {
        if (s == null || isEmpty()) {
            return null;
        }
        for (int i = Math.max(0, from); i <= s.length(); i++) {
            int end = matchAt(s, i, 0);
            if (end >= 0 && end > i && (!wholeWords || boundary(s, i) && boundary(s, end))) {
                return new int[] {i, end};
            }
        }
        return null;
    }

    /// How many times the query occurs in `s`, without overlaps.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// #### Returns
    ///
    /// the count
    public int count(String s) {
        int n = 0;
        int[] m = next(s, 0);
        while (m != null) {
            n++;
            m = next(s, m[1]);
        }
        return n;
    }

    /// `s` with every match replaced.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    /// - `with`: the replacement
    ///
    /// #### Returns
    ///
    /// the new text, or `s` itself when nothing matched
    public String replaceAll(String s, String with) {
        int[] m = next(s, 0);
        if (m == null) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        int at = 0;
        while (m != null) {
            b.append(s, at, m[0]).append(with);
            at = m[1];
            m = next(s, at);
        }
        return b.append(s, at, s.length()).toString();
    }

    // the end of a match of the pattern from pattern index p at text index i, or -1; a star
    // takes as little as it can, as a find bar's wildcard does
    private int matchAt(String s, int i, int p) {
        while (p < text.length()) {
            char c = text.charAt(p);
            if (wildcards && c == '*') {
                if (p == text.length() - 1) {
                    return wordEnd(s, i);
                }
                for (int k = i; k <= s.length(); k++) {
                    int e = matchAt(s, k, p + 1);
                    if (e >= 0) {
                        return e;
                    }
                }
                return -1;
            }
            if (i >= s.length()) {
                return -1;
            }
            if (!(wildcards && c == '?') && !same(c, s.charAt(i))) {
                return -1;
            }
            i++;
            p++;
        }
        return i;
    }

    // a trailing star runs to the end of the word, not the end of the text
    private static int wordEnd(String s, int i) {
        int e = i;
        while (e < s.length() && word(s.charAt(e))) {
            e++;
        }
        return e;
    }

    private boolean same(char a, char b) {
        return a == b || !matchCase && fold(a) == fold(b);
    }

    private static char fold(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + 32) : c;
    }

    private static boolean boundary(String s, int i) {
        return i <= 0 || i >= s.length() || !word(s.charAt(i - 1)) || !word(s.charAt(i));
    }

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
