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
package com.codename1.collab;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Writes operations and version vectors as text, and reads them back.
///
/// An operation is one line of tab-separated fields (kind, id, sequence number,
/// object, reference, key, value), so a log is a text file of
/// lines, a WebSocket frame can carry one or many, and a server can store a log
/// without understanding it. Tabs, newlines, carriage returns and backslashes in
/// a value are escaped, and a lone `~` stands for null.
@com.codename1.impl.SharedWithBackend
public final class OpCodec {
    private static final String NULL = "~";

    private OpCodec() {
    }

    /// One operation as one line, without the line break.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation
    ///
    /// #### Returns
    ///
    /// the line
    public static String encode(Op op) {
        StringBuilder sb = new StringBuilder(32);
        sb.append(op.getKind()).append('\t');
        sb.append(op.getId().toString()).append('\t');
        sb.append(op.getSeq()).append('\t');
        field(sb, op.getTarget());
        sb.append('\t');
        field(sb, op.getRef() == null ? null : op.getRef().toString());
        sb.append('\t');
        field(sb, op.getKey());
        sb.append('\t');
        field(sb, op.getValue());
        return sb.toString();
    }

    /// Reads a line written by `encode`.
    ///
    /// #### Parameters
    ///
    /// - `line`: the line
    ///
    /// #### Returns
    ///
    /// the operation
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the line is not an operation
    public static Op decode(String line) {
        List<String> f = split(line);
        if (f.size() != 7) {
            throw new IllegalArgumentException("Not an operation: " + line);
        }
        int kind = Integer.parseInt(f.get(0));
        OpId id = OpId.parse(f.get(1));
        long seq = Long.parseLong(f.get(2));
        String ref = f.get(4);
        return new Op(id, seq, f.get(3), kind, ref == null ? null : OpId.parse(ref), f.get(5), f.get(6));
    }

    /// Several operations, one per line.
    ///
    /// #### Parameters
    ///
    /// - `ops`: the operations
    ///
    /// #### Returns
    ///
    /// the text, each line ending in a line break
    public static String encodeAll(List<Op> ops) {
        StringBuilder sb = new StringBuilder(ops.size() * 24);
        for (Op op : ops) {
            sb.append(encode(op)).append('\n');
        }
        return sb.toString();
    }

    /// Reads text written by `encodeAll`. Blank lines are skipped.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// the operations
    public static List<Op> decodeAll(String text) {
        List<Op> out = new ArrayList<Op>();
        int start = 0;
        int n = text.length();
        while (start < n) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = n;
            }
            if (end > start) {
                out.add(decode(text.substring(start, end)));
            }
            start = end + 1;
        }
        return out;
    }

    /// A version vector as text: `replica=counter` pairs separated by commas.
    ///
    /// #### Parameters
    ///
    /// - `version`: the vector
    ///
    /// #### Returns
    ///
    /// the text
    public static String encodeVersion(Map<String, Long> version) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : version.entrySet()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(e.getKey()).append('=').append(e.getValue().longValue());
        }
        return sb.toString();
    }

    /// Reads text written by `encodeVersion`.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, or null
    ///
    /// #### Returns
    ///
    /// the vector, empty for null or empty text
    public static Map<String, Long> decodeVersion(String text) {
        Map<String, Long> out = new HashMap<String, Long>();
        if (text == null || text.length() == 0) {
            return out;
        }
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf(',', start);
            if (end < 0) {
                end = text.length();
            }
            int eq = text.lastIndexOf('=', end - 1);
            if (eq < start) {
                throw new IllegalArgumentException("Not a version: " + text);
            }
            out.put(text.substring(start, eq), Long.valueOf(Long.parseLong(text.substring(eq + 1, end))));
            start = end + 1;
        }
        return out;
    }

    static void field(StringBuilder sb, String s) {
        if (s == null) {
            sb.append(NULL);
            return;
        }
        if (s.length() > 0 && s.charAt(0) == '~') {
            sb.append('\\');
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                default:
                    if (lone(s, i)) {
                        // each character of a text is an operation of its own, so an emoji
                        // travels as two halves, and UTF-8 has no form for half of one
                        sb.append("\\u").append(Integer.toHexString(c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
    }

    /// Whether the character at `i` is half of a surrogate pair without its other half.
    private static boolean lone(String s, int i) {
        char c = s.charAt(i);
        if (c < 0xD800 || c > 0xDFFF) {
            return false;
        }
        if (c < 0xDC00) {
            return i + 1 >= s.length() || s.charAt(i + 1) < 0xDC00 || s.charAt(i + 1) > 0xDFFF;
        }
        return i == 0 || s.charAt(i - 1) < 0xD800 || s.charAt(i - 1) > 0xDBFF;
    }

    static List<String> split(String line) {
        List<String> out = new ArrayList<String>(6);
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        int n = line.length();
        for (int i = 0; i < n; i++) {
            char c = line.charAt(i);
            if (c == '\t') {
                out.add(finish(sb, any));
                sb.setLength(0);
                any = false;
            } else if (c == '\\' && i + 1 < n) {
                char e = line.charAt(++i);
                any = true;
                if (e == 't') {
                    sb.append('\t');
                } else if (e == 'n') {
                    sb.append('\n');
                } else if (e == 'r') {
                    sb.append('\r');
                } else if (e == 'u') {
                    if (i + 4 >= n) {
                        throw new IllegalArgumentException("Not an operation: " + line);
                    }
                    sb.append((char) Integer.parseInt(line.substring(i + 1, i + 5), 16));
                    i += 4;
                } else {
                    sb.append(e);
                }
            } else {
                sb.append(c);
            }
        }
        out.add(finish(sb, any));
        return out;
    }

    private static String finish(StringBuilder sb, boolean escaped) {
        if (!escaped && sb.length() == 1 && sb.charAt(0) == '~') {
            return null;
        }
        return sb.toString();
    }
}
