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

package com.codename1.gaming.platformer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A small JSON reader and writer for level files, shared by the app and the
/// server.
///
/// Numbers are read straight into fixed point (`Fx#parse`) as `Integer`s, never
/// through `double`, so `"speed": 1.5` means exactly the same thing on every
/// runtime. Objects become `Map`, arrays `List`, and `true`, `false` and `null`
/// what one would expect.
@com.codename1.impl.SharedWithBackend
public final class LevelJson {
    private final String src;
    private int pos;

    private LevelJson(String src) {
        this.src = src;
    }

    /// Parses JSON text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the JSON
    ///
    /// #### Returns
    ///
    /// the parsed value
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on malformed input, naming the offset
    public static Object parse(String text) {
        LevelJson p = new LevelJson(text);
        Object v = p.value();
        p.skipWs();
        if (p.pos != text.length()) {
            throw p.error("Trailing characters");
        }
        return v;
    }

    private IllegalArgumentException error(String msg) {
        return new IllegalArgumentException(msg + " at offset " + pos);
    }

    private void skipWs() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                pos++;
            } else {
                break;
            }
        }
    }

    private Object value() {
        skipWs();
        if (pos >= src.length()) {
            throw error("Unexpected end");
        }
        char c = src.charAt(pos);
        if (c == '{') {
            return object();
        }
        if (c == '[') {
            return array();
        }
        if (c == '"') {
            return string();
        }
        if (src.startsWith("true", pos)) {
            pos += 4;
            return Boolean.TRUE;
        }
        if (src.startsWith("false", pos)) {
            pos += 5;
            return Boolean.FALSE;
        }
        if (src.startsWith("null", pos)) {
            pos += 4;
            return null;
        }
        int start = pos;
        while (pos < src.length()) {
            char d = src.charAt(pos);
            if ((d >= '0' && d <= '9') || d == '-' || d == '+' || d == '.') {
                pos++;
            } else {
                break;
            }
        }
        if (start == pos) {
            throw error("Unexpected '" + c + "'");
        }
        try {
            return Integer.valueOf(Fx.parse(src.substring(start, pos)));
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage()); // NOPMD PreserveStackTrace - the message and position are the whole story
        }
    }

    private Map<String, Object> object() {
        Map<String, Object> m = new HashMap<String, Object>();
        pos++;
        skipWs();
        if (pos < src.length() && src.charAt(pos) == '}') {
            pos++;
            return m;
        }
        while (true) {
            skipWs();
            if (pos >= src.length() || src.charAt(pos) != '"') {
                throw error("Expected a key");
            }
            String key = string();
            skipWs();
            if (pos >= src.length() || src.charAt(pos) != ':') {
                throw error("Expected ':'");
            }
            pos++;
            m.put(key, value());
            skipWs();
            if (pos >= src.length()) {
                throw error("Unclosed object");
            }
            char c = src.charAt(pos++);
            if (c == '}') {
                return m;
            }
            if (c != ',') {
                throw error("Expected ',' or '}'");
            }
        }
    }

    private List<Object> array() {
        List<Object> l = new ArrayList<Object>();
        pos++;
        skipWs();
        if (pos < src.length() && src.charAt(pos) == ']') {
            pos++;
            return l;
        }
        while (true) {
            l.add(value());
            skipWs();
            if (pos >= src.length()) {
                throw error("Unclosed array");
            }
            char c = src.charAt(pos++);
            if (c == ']') {
                return l;
            }
            if (c != ',') {
                throw error("Expected ',' or ']'");
            }
        }
    }

    private String string() {
        pos++;
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            char c = src.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                if (pos >= src.length()) {
                    break;
                }
                char e = src.charAt(pos++);
                switch (e) {
                    case 'n':
                        sb.append('\n');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'u':
                        if (pos + 4 > src.length()) {
                            throw error("Bad escape");
                        }
                        sb.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                        pos += 4;
                        break;
                    default:
                        sb.append(e);
                        break;
                }
            } else {
                sb.append(c);
            }
        }
        throw error("Unclosed string");
    }

    /// Writes a JSON string literal.
    ///
    /// #### Parameters
    ///
    /// - `sb`: the output
    /// - `s`: the string
    public static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c < 0x20) {
                String hex = Integer.toHexString(c);
                sb.append("\\u");
                for (int k = hex.length(); k < 4; k++) {
                    sb.append('0');
                }
                sb.append(hex);
            } else {
                sb.append(c);
            }
        }
        sb.append('"');
    }

    /// A number field as fixed point.
    ///
    /// #### Parameters
    ///
    /// - `m`: the object
    /// - `key`: the field
    /// - `def`: the value when absent, fixed point
    ///
    /// #### Returns
    ///
    /// the field, fixed point
    public static int fx(Map<String, Object> m, String key, int def) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Integer ? ((Integer) v).intValue() : def;
    }

    /// A number field as a whole number (the fixed-point value floored).
    ///
    /// #### Parameters
    ///
    /// - `m`: the object
    /// - `key`: the field
    /// - `def`: the value when absent
    ///
    /// #### Returns
    ///
    /// the field
    public static int integer(Map<String, Object> m, String key, int def) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Integer ? Fx.floor(((Integer) v).intValue()) : def;
    }

    /// A string field.
    ///
    /// #### Parameters
    ///
    /// - `m`: the object
    /// - `key`: the field
    /// - `def`: the value when absent
    ///
    /// #### Returns
    ///
    /// the field
    public static String str(Map<String, Object> m, String key, String def) {
        Object v = m == null ? null : m.get(key);
        return v instanceof String ? (String) v : def;
    }

    /// An object field.
    ///
    /// #### Parameters
    ///
    /// - `m`: the object
    /// - `key`: the field
    ///
    /// #### Returns
    ///
    /// the nested object, or null
    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    /// An array field.
    ///
    /// #### Parameters
    ///
    /// - `m`: the object
    /// - `key`: the field
    ///
    /// #### Returns
    ///
    /// the list, or an empty list
    @SuppressWarnings("unchecked")
    public static List<Object> list(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
    }
}
