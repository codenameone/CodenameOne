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
package com.codename1.codevisualizer;

import com.codename1.io.JSONParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads the parsed JSON answers of a `ModelService` without casts that could fail:
/// `JSONParser` hands back maps, lists, strings and doubles, and every accessor here
/// checks the type before it converts.
final class Data {
    private Data() {
    }

    /// Parses one answer; a malformed one becomes an object with an `error` member.
    static Map<String, Object> parse(String json) {
        try {
            Map<String, Object> m = JSONParser.parseJSON(json);
            if (m != null) {
                return m;
            }
        } catch (IOException e) {
            return error(e.getMessage());
        }
        return error("empty answer");
    }

    static Map<String, Object> error(String message) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("error", message == null ? "failed" : message);
        return m;
    }

    static String error(Map<String, Object> answer) {
        Object e = answer.get("error");
        return e instanceof String ? (String) e : null;
    }

    static String s(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        if (v instanceof String) {
            return (String) v;
        }
        return v == null ? null : String.valueOf(v);
    }

    static String s(Map<String, Object> m, String key, String def) {
        String v = s(m, key);
        return v == null ? def : v;
    }

    static int i(Map<String, Object> m, String key, int def) {
        return num(m == null ? null : m.get(key), def);
    }

    static int num(Object v, int def) {
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt((String) v);
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object v) {
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    static Map<String, Object> map(Map<String, Object> m, String key) {
        return map(m == null ? null : m.get(key));
    }

    /// The list under `key`, or an empty one.
    @SuppressWarnings("unchecked")
    static List<Object> list(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object v) {
        return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
    }

    /// The maps of the list under `key`, skipping anything else.
    static List<Map<String, Object>> maps(Map<String, Object> m, String key) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Object o : list(m, key)) {
            Map<String, Object> e = map(o);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    /// The last path segment, for labels.
    static String fileName(String path) {
        if (path == null) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /// The editor language for a file, by extension, folded by hand rather than by
    /// `toLowerCase`, which depends on the device's locale.
    static String language(String path) {
        String p = path == null ? "" : path;
        int dot = p.lastIndexOf('.');
        String ext = dot < 0 ? "" : asciiLower(p.substring(dot + 1));
        if ("java".equals(ext)) {
            return "java";
        }
        if ("kt".equals(ext) || "kts".equals(ext)) {
            return "kotlin";
        }
        if ("c".equals(ext) || "h".equals(ext) || "m".equals(ext)) {
            return "c";
        }
        if ("cpp".equals(ext) || "cc".equals(ext) || "cxx".equals(ext) || "mm".equals(ext) || "hpp".equals(ext)) {
            return "cpp";
        }
        if ("js".equals(ext)) {
            return "javascript";
        }
        if ("py".equals(ext)) {
            return "python";
        }
        if ("css".equals(ext)) {
            return "css";
        }
        if ("xml".equals(ext)) {
            return "xml";
        }
        if ("json".equals(ext)) {
            return "json";
        }
        return "text";
    }

    static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return sb.toString();
    }

    /// `s` on one line, cut to `max` characters with an ellipsis.
    static String shortName(String s, int max) {
        if (s == null) {
            return "";
        }
        String one = s.replace('\n', ' ');
        return one.length() <= max ? one : one.substring(0, Math.max(1, max - 3)) + "...";
    }
}
