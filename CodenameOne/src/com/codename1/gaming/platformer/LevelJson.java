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

import com.codename1.io.JSONParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A small JSON reader and writer for level files, shared by the app and the
/// server.
///
/// Parsing is `com.codename1.io.JSONParser`'s, with one difference: numbers are
/// read from their text straight into fixed point (`Fx#parse`) as `Integer`s,
/// never through `double`, so `"speed": 1.5` means exactly the same thing on
/// every runtime -- the server replays a run with these values and must reach
/// the hash the device did. Objects become `Map` (in document order), arrays
/// `List`, and `true`, `false` and `null` what one would expect.
@com.codename1.impl.SharedWithBackend
public final class LevelJson {

    private LevelJson() {
    }

    /// `JSONParser` with every number read from its text into fixed point.
    private static final class FixedPointParser extends JSONParser {
        FixedPointParser() {
            setUseBooleanInstance(true);
            setIncludeNullsInstance(true);
        }

        /// The first number that could not be read. JSONParser logs an
        /// exception thrown inside a parse and returns what it has, so a value
        /// out of fixed-point range would otherwise vanish and its field
        /// silently take its default.
        private IllegalArgumentException failure;

        @Override
        protected Object numberValue(String text) {
            try {
                return Integer.valueOf(Fx.parse(text));
            } catch (IllegalArgumentException e) {
                if (failure == null) {
                    failure = e;
                }
                return Integer.valueOf(0);
            }
        }
    }

    /// Parses JSON text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the JSON
    ///
    /// #### Returns
    ///
    /// a `Map` for an object, a `List` for an array
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the text is neither, or a number is
    ///   out of fixed-point range
    public static Object parse(String text) {
        String trimmed = text == null ? "" : text.trim();
        boolean array = trimmed.startsWith("[");
        if (!array && !trimmed.startsWith("{")) {
            throw new IllegalArgumentException("Expected a JSON object or array");
        }
        Map<String, Object> root;
        try {
            Reader r = new InputStreamReader(new ByteArrayInputStream(trimmed.getBytes("UTF-8")), "UTF-8");
            FixedPointParser parser = new FixedPointParser();
            root = parser.parseJSON(r);
            if (parser.failure != null) {
                throw parser.failure;
            }
        } catch (IOException e) {
            throw new IllegalArgumentException(e.getMessage()); // NOPMD PreserveStackTrace - a bad document is the caller's to report
        }
        // JSONParser wraps a top-level array under "root".
        return array ? root.get("root") : root;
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
