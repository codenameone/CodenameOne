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
package com.codename1.ai.edit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// An edit script: one operation per line, the operation's name followed by `name=value`
/// arguments. It is how a model that cannot call tools (`LlmClient.system()`,
/// `LlmClient.local(...)`) edits, and a compact way to record or replay edits.
///
/// ```
/// adjust brightness=0.15 contrast=0.1
/// crop x=40 y=0 width=1200 height=900
/// add_text text="Summer 2026" x=60 y=820 size=64 color=#ffffff
/// ```
///
/// A value with spaces is quoted, and `\"` escapes a quote inside it. A value that starts
/// with `{` or `[` is JSON and runs to its matching bracket. Blank lines, lines starting with
/// `#` or `//`, and Markdown code fences are ignored, so a model's reply can be parsed as it
/// is. A line whose first word is not a known operation is skipped and reported.
public final class EditScript {

    /// One parsed line.
    public static final class Command {
        private final String name;
        private final Map<String, Object> args;
        private final int line;

        Command(String name, Map<String, Object> args, int line) {
            this.name = name;
            this.args = args;
            this.line = line;
        }

        /// The operation's name.
        public String getName() {
            return name;
        }

        /// The arguments.
        public EditArguments getArguments() {
            return new EditArguments(args);
        }

        /// The line it came from, counting from 1.
        public int getLine() {
            return line;
        }
    }

    private EditScript() {
    }

    /// Parses a script.
    ///
    /// #### Parameters
    ///
    /// - `text`: the script, or a model's reply holding one
    ///
    /// #### Returns
    ///
    /// the commands in order
    public static List<Command> parse(String text) {
        List<Command> out = new ArrayList<Command>();
        if (text == null) {
            return out;
        }
        String[] lines = splitLines(text);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.length() == 0 || l.startsWith("#") || l.startsWith("//") || l.startsWith("```")) {
                continue;
            }
            if (l.startsWith("- ") || l.startsWith("* ")) {
                l = l.substring(2).trim();
            }
            Command c = parseLine(l, i + 1);
            if (c != null) {
                out.add(c);
            }
        }
        return out;
    }

    /// Writes one command as a script line; the inverse of `parse`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the operation
    /// - `args`: its arguments
    private static boolean needsQuotes(String v) {
        if (v.length() == 0) {
            return true;
        }
        char lead = v.charAt(0);
        if (lead == '\'' || lead == '{' || lead == '[') {
            // parse reads these as a single-quoted string or as JSON
            return true;
        }
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c <= ' ' || c == '"' || c == '=') {
                return true;
            }
        }
        return false;
    }

    public static String format(String name, Map<String, Object> args) {
        StringBuilder b = new StringBuilder(name);
        if (args != null) {
            for (Map.Entry<String, Object> e : args.entrySet()) {
                if (e.getValue() == null) {
                    continue;
                }
                b.append(' ').append(e.getKey()).append('=');
                String v = String.valueOf(e.getValue());
                if (needsQuotes(v)) {
                    b.append('"');
                    for (int i = 0; i < v.length(); i++) {
                        char c = v.charAt(i);
                        if (c == '\n') {
                            b.append("\\n");
                            continue;
                        }
                        if (c == '\t') {
                            b.append("\\t");
                            continue;
                        }
                        if (c == '\r') {
                            b.append("\\r");
                            continue;
                        }
                        if (c == '"' || c == '\\') {
                            b.append('\\');
                        }
                        b.append(c);
                    }
                    b.append('"');
                } else {
                    b.append(v);
                }
            }
        }
        return b.toString();
    }

    private static String[] splitLines(String text) {
        List<String> l = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                l.add(text.substring(start, i));
                start = i + 1;
            }
        }
        l.add(text.substring(start));
        return l.toArray(new String[l.size()]);
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-';
    }

    private static Command parseLine(String l, int line) {
        int i = 0;
        int n = l.length();
        while (i < n && isNameChar(l.charAt(i))) {
            i++;
        }
        if (i == 0) {
            return null;
        }
        String name = l.substring(0, i);
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        while (i < n) {
            while (i < n && (l.charAt(i) == ' ' || l.charAt(i) == '\t' || l.charAt(i) == ',')) {
                i++;
            }
            int ks = i;
            while (i < n && isNameChar(l.charAt(i))) {
                i++;
            }
            if (ks == i) {
                break;
            }
            String key = l.substring(ks, i);
            if (i >= n || l.charAt(i) != '=' && l.charAt(i) != ':') {
                args.put(key, Boolean.TRUE);
                continue;
            }
            i++;
            if (i >= n) {
                args.put(key, "");
                break;
            }
            char c = l.charAt(i);
            if (c == '"' || c == '\'') {
                StringBuilder v = new StringBuilder();
                i++;
                while (i < n && l.charAt(i) != c) {
                    char ch = l.charAt(i);
                    if (ch == '\\' && i + 1 < n) {
                        i++;
                        ch = l.charAt(i);
                        if (ch == 'n') {
                            ch = '\n';
                        } else if (ch == 't') {
                            ch = '\t';
                        } else if (ch == 'r') {
                            ch = '\r';
                        }
                    }
                    v.append(ch);
                    i++;
                }
                i++;
                args.put(key, v.toString());
            } else if (c == '{' || c == '[') {
                int end = matching(l, i);
                String json = l.substring(i, end);
                i = end;
                args.put(key, parseJsonValue(json));
            } else {
                int vs = i;
                while (i < n && l.charAt(i) != ' ' && l.charAt(i) != '\t') {
                    i++;
                }
                args.put(key, literal(l.substring(vs, i)));
            }
        }
        return new Command(name, args, line);
    }

    private static int matching(String l, int start) {
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < l.length(); i++) {
            char c = l.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return l.length();
    }

    private static Object parseJsonValue(String json) {
        Map<String, Object> m = EditJson.parseObject("{\"v\":" + json + "}");
        Object v = m.get("v");
        return v == null ? json : v;
    }

    private static Object literal(String v) {
        if ("true".equals(v)) {
            return Boolean.TRUE;
        }
        if ("false".equals(v)) {
            return Boolean.FALSE;
        }
        return v;
    }
}
