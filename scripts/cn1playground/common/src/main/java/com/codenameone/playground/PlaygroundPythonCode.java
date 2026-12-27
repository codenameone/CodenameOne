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
package com.codenameone.playground;

import java.util.ArrayList;
import java.util.List;

/// Python source as statements: what the editor and Download read of a program without
/// compiling it. Text in a literal or a comment is not code, and a statement may take
/// several lines.
final class PlaygroundPythonCode {
    private PlaygroundPythonCode() {
    }

    /// A statement, or the header of a block.
    static final class Line {
        /// Where it begins and ends in the source, without its indentation and comment.
        final int start;
        final int end;
        final int indent;
        /// Its text, with blanks for what its literals say.
        final String code;
        /// The `def` or `class` it is in, or null for the module's own.
        final Line scope;

        Line(int start, int end, int indent, String code, Line scope) {
            this.start = start;
            this.end = end;
            this.indent = indent;
            this.code = code;
            this.scope = scope;
        }

        boolean isClass() {
            return code.startsWith("class ");
        }

        boolean isDef() {
            return code.startsWith("def ") || code.startsWith("async def ");
        }

        /// Whether it is the header of a function of this name.
        boolean defines(String name) {
            int at = PlaygroundJavaProgram.indexOfWord(code, name, 0);
            return isDef() && at >= 0 && at == skipSpace(code, code.indexOf("def ") + 4);
        }

        /// Whether it is the header of a function with a parameter of this name.
        boolean takes(String name) {
            if (!isDef()) {
                return false;
            }
            for (int at = PlaygroundJavaProgram.indexOfWord(code, name, 0); at >= 0;
                    at = PlaygroundJavaProgram.indexOfWord(code, name, at + 1)) {
                int before = at - 1;
                while (before > 0 && code.charAt(before) <= ' ') {
                    before--;
                }
                if (before >= 0 && "(,*".indexOf(code.charAt(before)) >= 0) {
                    return true;
                }
            }
            return false;
        }

        /// Whether it is `global name` or `nonlocal name`.
        boolean declares(String keyword, String name) {
            return code.startsWith(keyword + " ") && PlaygroundJavaProgram.indexOfWord(code, name, keyword.length()) >= 0;
        }

        /// Whether an assignment outside brackets may give the name a value.
        boolean mayAssign(String name) {
            int depth = 0;
            int from = 0;
            for (int i = 0; i < code.length(); i++) {
                char ch = code.charAt(i);
                if ("([{".indexOf(ch) >= 0) {
                    depth++;
                } else if (")]}".indexOf(ch) >= 0) {
                    depth--;
                } else if (ch == '=' && depth == 0) {
                    if (i + 1 < code.length() && code.charAt(i + 1) == '=') {
                        i++;
                        continue;
                    }
                    if (PlaygroundJavaProgram.indexOfWord(code.substring(from, i), name, 0) >= 0) {
                        return true;
                    }
                    from = i + 1;
                }
            }
            return false;
        }

        /// Where in the source the value begins that it assigns to the name alone, 0 when
        /// it binds the name in another way, or -1 when it does not.
        int valueOf(String name) {
            if (code.startsWith(name)) {
                int at = skipSpace(code, name.length());
                if (at < code.length() && code.charAt(at) == ':') {
                    at = code.indexOf('=', at);
                }
                if (at > 0 && at < code.length() && code.charAt(at) == '=' && !code.startsWith("==", at)) {
                    return start + at + 1;
                }
            }
            int in = code.startsWith("for ") ? code.indexOf(" in ") : -1;
            if (in > 0 && PlaygroundJavaProgram.indexOfWord(code.substring(0, in), name, 4) >= 0) {
                return 0;
            }
            for (int as = code.indexOf(" as "); as >= 0; as = code.indexOf(" as ", as + 1)) {
                if (PlaygroundJavaProgram.indexOfWord(code, name, as) == skipSpace(code, as + 4)) {
                    return 0;
                }
            }
            return defines(name) ? 0 : -1;
        }
    }

    static List<Line> lines(String source) {
        String code = code(source);
        List<Line> lines = new ArrayList<Line>();
        List<Line> open = new ArrayList<Line>();
        int next;
        for (int at = 0; at < code.length(); at = next) {
            int nl = code.indexOf('\n', at);
            int end = nl < 0 ? code.length() : nl;
            next = end + 1;
            int start = skipSpace(code, at);
            if (start >= end) {
                continue;
            }
            while (code.charAt(end - 1) <= ' ') {
                end--;
            }
            int indent = start - at;
            while (!open.isEmpty() && open.get(open.size() - 1).indent >= indent) {
                open.remove(open.size() - 1);
            }
            Line line = new Line(start, end, indent, code.substring(start, end),
                    open.isEmpty() ? null : open.get(open.size() - 1));
            lines.add(line);
            if (line.isDef() || line.isClass()) {
                open.add(line);
            }
        }
        return lines;
    }

    /// The source with blanks for its comments, for what its literals say and for the line
    /// breaks inside a statement, each character where it was.
    private static String code(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int depth = 0;
        int i = 0;
        while (i < source.length()) {
            char ch = source.charAt(i);
            if (ch == '#') {
                int nl = source.indexOf('\n', i);
                for (int end = nl < 0 ? source.length() : nl; i < end; i++) {
                    out.append(' ');
                }
                continue;
            }
            if (ch == '"' || ch == '\'') {
                String quote = String.valueOf(ch);
                boolean block = source.startsWith(quote + quote + quote, i);
                if (block) {
                    quote += quote + quote;
                }
                out.append(quote);
                i += quote.length();
                while (i < source.length() && !source.startsWith(quote, i) && (block || source.charAt(i) != '\n')) {
                    if (source.charAt(i) == '\\' && i + 1 < source.length()) {
                        out.append(' ');
                        i++;
                    }
                    out.append(' ');
                    i++;
                }
                if (source.startsWith(quote, i)) {
                    out.append(quote);
                    i += quote.length();
                }
                continue;
            }
            if ("([{".indexOf(ch) >= 0) {
                depth++;
            } else if (")]}".indexOf(ch) >= 0) {
                depth = Math.max(0, depth - 1);
            }
            if (ch == '\\' && source.startsWith("\n", i + 1)) {
                out.append("  ");
                i += 2;
                continue;
            }
            out.append(ch == '\n' && depth > 0 ? ' ' : ch);
            i++;
        }
        return out.toString();
    }

    private static int skipSpace(String text, int from) {
        int at = from;
        while (at < text.length() && text.charAt(at) != '\n' && text.charAt(at) <= ' ') {
            at++;
        }
        return at;
    }
}
