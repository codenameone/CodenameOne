/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ai.rag;

import java.util.ArrayList;
import java.util.List;

/// Cuts a document into passages of about `maxChars`, on paragraph and then
/// sentence boundaries, so that a retrieved passage reads as whole sentences.
@com.codename1.impl.SharedWithBackend
public final class Chunker {
    private final int maxChars;

    /// A chunker.
    ///
    /// #### Parameters
    ///
    /// - `maxChars`: the target passage length; 800 suits most embedding models
    public Chunker(int maxChars) {
        if (maxChars < 100) {
            throw new IllegalArgumentException("maxChars must be at least 100");
        }
        this.maxChars = maxChars;
    }

    /// Splits text into passages.
    public List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) {
            return out;
        }
        StringBuilder current = new StringBuilder();
        for (String para : paragraphs(text)) {
            if (para.length() > maxChars) {
                flush(current, out);
                for (String piece : sentences(para)) {
                    if (current.length() + piece.length() + 1 > maxChars) {
                        flush(current, out);
                    }
                    if (piece.length() > maxChars) {
                        int i = 0;
                        while (i < piece.length()) {
                            int end = Math.min(piece.length(), i + maxChars);
                            // never between the halves of a surrogate pair
                            if (end < piece.length() && end - i > 1
                                    && Character.isHighSurrogate(piece.charAt(end - 1))) {
                                end--;
                            }
                            out.add(piece.substring(i, end));
                            i = end;
                        }
                    } else {
                        append(current, piece, " ");
                    }
                }
                flush(current, out);
            } else {
                if (current.length() + para.length() + 2 > maxChars) {
                    flush(current, out);
                }
                append(current, para, "\n\n");
            }
        }
        flush(current, out);
        return out;
    }

    private static void append(StringBuilder b, String s, String sep) {
        if (b.length() > 0) {
            b.append(sep);
        }
        b.append(s);
    }

    private static void flush(StringBuilder b, List<String> out) {
        String s = b.toString().trim();
        if (s.length() > 0) {
            out.add(s);
        }
        b.setLength(0);
    }

    static List<String> paragraphs(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        int newlines = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                continue;
            }
            if (c == '\n') {
                newlines++;
                if (newlines == 2) {
                    flush(b, out);
                }
                continue;
            }
            if (newlines == 1 && b.length() > 0) {
                b.append(' ');
            }
            newlines = 0;
            b.append(c);
        }
        flush(b, out);
        return out;
    }

    static List<String> sentences(String para) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < para.length(); i++) {
            char c = para.charAt(i);
            if ((c == '.' || c == '?' || c == '!') && (i + 1 == para.length() || para.charAt(i + 1) == ' ')) {
                String s = para.substring(start, i + 1).trim();
                if (s.length() > 0) {
                    out.add(s);
                }
                start = i + 1;
            }
        }
        String rest = para.substring(start).trim();
        if (rest.length() > 0) {
            out.add(rest);
        }
        return out;
    }
}
