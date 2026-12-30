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
package com.codename1.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// JSON for `JSON.stringify`/`JSON.parse` and Python's `json.dumps`/`json.loads`.
final class Json {
    private final String s;
    private final boolean py;
    private int at;
    /// How many arrays and objects the value being read is inside.
    private int nest;

    private Json(String s, boolean py) {
        this.s = s;
        this.py = py;
    }

    /// Writes `v` as JSON. Each value written is a step and each string is paid for by its
    /// length, because a shared value is written once per reference: thirty levels of
    /// `a = [a, a]` are a small graph and a text of a billion values.
    static String write(Object v, Ctx c) {
        return write(v, c, null, false);
    }

    /// `indent` is what one level is indented by, or null to write everything on one line;
    /// `sorted` orders the keys of each object, as Python's `sort_keys` does.
    static String write(Object v, Ctx c, String indent, boolean sorted) {
        StringBuilder sb = new StringBuilder();
        write(sb, v, c, new ArrayList<Object>(), indent, sorted);
        return sb.toString();
    }

    private static void newline(StringBuilder sb, Ctx c, String indent, int levels) {
        if (indent != null) {
            Ops.chargeConcat(c, 0, 1 + indent.length() * (long) levels);
            sb.append('\n');
            for (int i = 0; i < levels; i++) {
                sb.append(indent);
            }
        }
    }

    // JSON has no way to write a value inside itself: both languages refuse it
    private static void enterContainer(List<Object> open, Object v, boolean py) {
        if (!Ops.enter(open, v)) {
            String m = py ? "Circular reference detected" : "Converting circular structure to JSON";
            throw new ScriptException((py ? "ValueError: " : "TypeError: ") + m, 0,
                    new ScriptError(py ? "ValueError" : "TypeError", m));
        }
    }

    private static void write(StringBuilder sb, Object v, Ctx c, List<Object> open, String indent,
            boolean sorted) {
        boolean py = c.py;
        c.step(0);
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Boolean) {
            sb.append(((Boolean) v).booleanValue() ? "true" : "false");
        } else if (v instanceof Long) {
            sb.append(((Long) v).longValue());
        } else if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                sb.append(py ? Ops.numStr(d, false) : "null");
            } else {
                sb.append(Ops.numStr(d, py));
            }
        } else if (v instanceof String) {
            String t = (String) v;
            Ops.chargeText(c, 0, t.length(), sb.length() + (long) t.length());
            sb.append('"');
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (ch == '"' || ch == '\\') {
                    sb.append('\\').append(ch);
                } else if (ch == '\n') {
                    sb.append("\\n");
                } else if (ch == '\r') {
                    sb.append("\\r");
                } else if (ch == '\t') {
                    sb.append("\\t");
                } else if (ch < 0x20 || py && ch > 0x7e) {
                    String hex = Integer.toHexString(ch);
                    sb.append("\\u");
                    for (int k = hex.length(); k < 4; k++) {
                        sb.append('0');
                    }
                    sb.append(hex);
                } else {
                    sb.append(ch);
                }
            }
            sb.append('"');
        } else if (v instanceof List) {
            enterContainer(open, v, py);
            sb.append('[');
            List<?> l = (List<?>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(py && indent == null ? ", " : ",");
                }
                newline(sb, c, indent, open.size());
                write(sb, l.get(i), c, open, indent, sorted);
            }
            if (!l.isEmpty()) {
                newline(sb, c, indent, open.size() - 1);
            }
            sb.append(']');
            open.remove(open.size() - 1);
        } else if (v instanceof Map) {
            enterContainer(open, v, py);
            sb.append('{');
            boolean first = true;
            Map<?, ?> m = (Map<?, ?>) v;
            List<Object> keys = new ArrayList<Object>(m.keySet());
            if (sorted) {
                Builtins.sortPy(c, keys, null, false, 0);
            }
            for (Object k : keys) {
                Object value = m.get(k);
                if (!py && value instanceof ScriptFunction) {
                    continue;
                }
                if (!first) {
                    sb.append(py && indent == null ? ", " : ",");
                }
                first = false;
                newline(sb, c, indent, open.size());
                write(sb, Ops.toStr(k, false, c), c, open, indent, sorted);
                sb.append(py || indent != null ? ": " : ":");
                write(sb, value, c, open, indent, sorted);
            }
            if (!first) {
                newline(sb, c, indent, open.size() - 1);
            }
            sb.append('}');
            open.remove(open.size() - 1);
        } else if (v instanceof Range) {
            // as CPython: a range is not JSON, and writing one would build it whole
            throw new ScriptException("TypeError: Object of type range is not JSON serializable", 0,
                    new ScriptError("TypeError", "Object of type range is not JSON serializable"));
        } else if (py) {
            String m = "Object of type " + Ops.typeName(v, true) + " is not JSON serializable";
            throw new ScriptException("TypeError: " + m, 0, new ScriptError("TypeError", m));
        } else if (v instanceof ScriptFunction) {
            // an array keeps its length: a function in it becomes null
            sb.append("null");
        } else {
            write(sb, String.valueOf(v), c, open, indent, sorted);
        }
    }

    static Object read(String text, boolean py) {
        Json j = new Json(text, py);
        j.ws();
        Object v = j.value();
        j.ws();
        if (j.at < text.length()) {
            throw new IllegalArgumentException("Unexpected text at " + j.at);
        }
        return v;
    }

    private void ws() {
        while (at < s.length() && " \t\r\n".indexOf(s.charAt(at)) >= 0) {
            at++;
        }
    }

    private IllegalArgumentException bad() {
        return new IllegalArgumentException("Bad JSON at position " + at);
    }

    /// Reads a value. The text is somebody else's, so its depth is bounded as the writer's
    /// is: running out of stack is a crash on a device, not an error a script can catch.
    private Object value() {
        if (at >= s.length() || nest >= Ops.MAX_NEST) {
            throw bad();
        }
        nest++;
        try {
            return value0();
        } finally {
            nest--;
        }
    }

    private Object value0() {
        char ch = s.charAt(at);
        if (ch == '{') {
            at++;
            Map<Object, Object> m = Ops.newMap();
            ws();
            if (at < s.length() && s.charAt(at) == '}') {
                at++;
                return m;
            }
            while (true) {
                ws();
                if (at >= s.length() || s.charAt(at) != '"') {
                    throw bad();
                }
                String k = string();
                ws();
                expect(':');
                ws();
                m.put(k, value());
                ws();
                if (at < s.length() && s.charAt(at) == ',') {
                    at++;
                } else {
                    expect('}');
                    return m;
                }
            }
        }
        if (ch == '[') {
            at++;
            List<Object> l = new ArrayList<Object>();
            ws();
            if (at < s.length() && s.charAt(at) == ']') {
                at++;
                return l;
            }
            while (true) {
                ws();
                l.add(value());
                ws();
                if (at < s.length() && s.charAt(at) == ',') {
                    at++;
                } else {
                    expect(']');
                    return l;
                }
            }
        }
        if (ch == '"') {
            return string();
        }
        if (s.startsWith("true", at)) {
            at += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", at)) {
            at += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", at)) {
            at += 4;
            return null;
        }
        if (py) {
            // not JSON, but what json.dumps writes for them and json.loads takes back
            if (s.startsWith("NaN", at)) {
                at += 3;
                return Double.valueOf(Double.NaN);
            }
            if (s.startsWith("Infinity", at)) {
                at += 8;
                return Double.valueOf(Double.POSITIVE_INFINITY);
            }
            if (s.startsWith("-Infinity", at)) {
                at += 9;
                return Double.valueOf(Double.NEGATIVE_INFINITY);
            }
        }
        // the JSON number grammar, checked before conversion: Java's parsers would also
        // take forms JSON forbids, such as +1, 01, .5 and 1.
        // -?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?
        int start = at;
        boolean real = false;
        if (at < s.length() && s.charAt(at) == '-') {
            at++;
        }
        if (at < s.length() && s.charAt(at) == '0') {
            at++;
        } else if (digits() == 0) {
            throw bad();
        }
        if (at < s.length() && s.charAt(at) == '.') {
            at++;
            real = true;
            if (digits() == 0) {
                throw bad();
            }
        }
        if (at < s.length() && (s.charAt(at) == 'e' || s.charAt(at) == 'E')) {
            at++;
            real = true;
            if (at < s.length() && (s.charAt(at) == '+' || s.charAt(at) == '-')) {
                at++;
            }
            if (digits() == 0) {
                throw bad();
            }
        }
        String n = s.substring(start, at);
        try {
            if (py && !real) {
                return Long.valueOf(Long.parseLong(n));
            }
            return Double.valueOf(Double.parseDouble(n));
        } catch (NumberFormatException e) {
            throw bad();
        }
    }

    /// Skips a run of digits and answers how many there were.
    private int digits() {
        int from = at;
        while (at < s.length() && s.charAt(at) >= '0' && s.charAt(at) <= '9') {
            at++;
        }
        return at - from;
    }

    private void expect(char ch) {
        if (at >= s.length() || s.charAt(at) != ch) {
            throw bad();
        }
        at++;
    }

    private String string() {
        at++;
        StringBuilder sb = new StringBuilder();
        while (at < s.length()) {
            char ch = s.charAt(at++);
            if (ch == '"') {
                return sb.toString();
            }
            if (ch < 0x20) {
                // JSON has these only as escapes
                throw bad();
            }
            if (ch != '\\') {
                sb.append(ch);
                continue;
            }
            if (at >= s.length()) {
                break;
            }
            char e = s.charAt(at++);
            if (e == 'n') {
                sb.append('\n');
            } else if (e == 't') {
                sb.append('\t');
            } else if (e == 'r') {
                sb.append('\r');
            } else if (e == 'b') {
                sb.append('\b');
            } else if (e == 'f') {
                sb.append('\f');
            } else if (e == 'u' && at + 4 <= s.length()) {
                int code = 0;
                for (int i = 0; i < 4; i++) {
                    int d = Character.digit(s.charAt(at++), 16);
                    if (d < 0) {
                        throw bad();
                    }
                    code = code * 16 + d;
                }
                sb.append((char) code);
            } else if (e == '"' || e == '\\' || e == '/') {
                sb.append(e);
            } else {
                throw bad();
            }
        }
        throw bad();
    }
}
