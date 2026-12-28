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
package com.codename1.appadvisor;

import com.codename1.io.JSONParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads the parsed JSON answers of the `AdvisorService` without casts that could fail:
/// the parser hands back maps, lists, strings, booleans, longs and doubles, and every
/// accessor checks the type before it converts.
final class Data {
    private Data() {
    }

    /// Parses one answer. A top-level array is under `root`, as `JSONParser` puts it;
    /// a malformed answer becomes an object with an `error` member.
    static Map<String, Object> parse(String json) {
        try {
            // The defaults make a string of `false` and a double of 3, and the assistant tools answer
            // with what was read here.
            JSONParser p = new JSONParser();
            p.setUseBooleanInstance(true);
            p.setUseLongsInstance(true);
            Map<String, Object> m = json == null || json.length() == 0 ? null
                    : p.parseJSON(new InputStreamReader(new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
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
        Object e = answer == null ? null : answer.get("error");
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
        Object v = m == null ? null : m.get(key);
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

    static boolean b(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return Boolean.TRUE.equals(v) || "true".equals(v);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object v) {
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    static Map<String, Object> map(Map<String, Object> m, String key) {
        return map(m == null ? null : m.get(key));
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object v) {
        return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
    }

    static List<Object> list(Map<String, Object> m, String key) {
        return list(m == null ? null : m.get(key));
    }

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

    static List<String> strings(Map<String, Object> m, String key) {
        List<String> out = new ArrayList<String>();
        for (Object o : list(m, key)) {
            out.add(o == null ? "" : String.valueOf(o));
        }
        return out;
    }

    /// ASCII lower case; String.toLowerCase is locale sensitive.
    static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    /// What stays the same of a finding while the lines around it move and its numbers change: the rule and
    /// what it is about. Its message is no part of it, or a finding that reads differently would pass for
    /// a fixed one. Several of a rule in one file share a key, and [#open] counts them.
    static String key(Map<String, Object> check) {
        String subject = s(check, "subject", "");
        return s(check, "id", "") + '|' + (subject.length() > 0 ? subject : place(s(check, "where", "")));
    }

    /// A place without its line. In an address, what follows the last colon is no line.
    private static String place(String where) {
        int colon = where.lastIndexOf(':');
        if (colon < 0 || colon == where.length() - 1 || where.indexOf("://") >= 0) {
            return where;
        }
        for (int i = colon + 1; i < where.length(); i++) {
            if (where.charAt(i) < '0' || where.charAt(i) > '9') {
                return where;
            }
        }
        return where.substring(0, colon);
    }

    /// How many open findings have this key, or how many there are for null.
    static int open(Map<String, Object> report, String key) {
        int n = 0;
        for (Map<String, Object> c : maps(report, "checks")) {
            n += Views.isOpen(c) && (key == null || key.equals(key(c))) ? 1 : 0;
        }
        return n;
    }

    /// Where this finding is in a new report: the open one with its key and its message, else the first
    /// with its key, else -1.
    static int number(Map<String, Object> report, Map<String, Object> check) {
        int i = 0;
        int first = -1;
        for (Map<String, Object> c : maps(report, "checks")) {
            if (Views.isOpen(c) && key(check).equals(key(c))) {
                if (s(check, "message", "").equals(s(c, "message", ""))) {
                    return i;
                }
                first = first < 0 ? i : first;
            }
            i++;
        }
        return first;
    }

    /// Whether a finding that is gone was settled. It was not when the rule could not be checked, or had
    /// nothing to check because something else broke: without an icon nothing is wrong with its colours.
    /// A rule with nothing left to check and no `more` findings is settled: the hint it was about went.
    static boolean isSettled(Map<String, Object> report, String id, int more) {
        for (Map<String, Object> c : maps(report, "checks")) {
            String outcome = s(c, "outcome", "");
            if (id.equals(s(c, "id")) && ("NOT_CHECKED".equals(outcome) || "NOT_APPLICABLE".equals(outcome) && more > 0)) {
                return false;
            }
        }
        return true;
    }
}
