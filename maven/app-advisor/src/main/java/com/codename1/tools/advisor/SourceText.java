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
package com.codename1.tools.advisor;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/// A source file as the rules read it: every text in double quotes, whatever the language writes, and
/// markup without what is not content. No line moves, so a line's number holds in both.
///
/// Each reader goes over the characters once. A file can be generated and large.
final class SourceText {
    private final String text;
    /// The tags a text of Android has within it.
    private static final Set<String> STYLES = new HashSet<String>(Arrays.asList("b", "i", "u", "s", "em", "strong", "tt",
            "big", "small", "sup", "sub", "strike", "font", "xliff:g"));

    private final StringBuilder out;
    private int at;
    private boolean unclosed;

    private SourceText(String text) {
        this.text = text;
        this.out = new StringBuilder(text.length() + 16);
    }

    static boolean isMarkup(String type) {
        return "xml".equals(type) || "fxml".equals(type) || "gui".equals(type);
    }

    /// `text` of a file with the extension `type`.
    static String readable(String type, String text) {
        if (isMarkup(type)) {
            return new SourceText(text).markup();
        }
        return "py".equals(type) || "dart".equals(type) ? new SourceText(text).quotes("dart".equals(type)) : text;
    }

    private String markup() {
        while (at < text.length()) {
            if (text.startsWith("<!--", at)) {
                skip(after("-->", at + 4));
            } else if (text.startsWith("<![CDATA[", at)) {
                at += "<![CDATA[".length();
                int end = text.indexOf("]]>", at);
                end = end < 0 ? text.length() : end;
                quoted(text.substring(at, end));
                at = Math.min(text.length(), end + 3);
            } else if (text.startsWith("<!DOCTYPE", at)) {
                doctype();
            } else if (!unclosed && text.startsWith("<?", at)) {
                int end = text.indexOf("?>", at);
                unclosed = end < 0;
                skip(end < 0 ? at : end + 2);
            } else if (text.charAt(at) == '<' && styleEnd() < 0) {
                tag();
            } else {
                content();
            }
        }
        return out.toString();
    }

    /// The place after `end`, or the end of the file without one.
    private int after(String end, int from) {
        int i = text.indexOf(end, from);
        return i < 0 ? text.length() : i + end.length();
    }

    /// Leaves out what is before `end`, but for its line breaks.
    private void skip(int end) {
        for (; at < end; at++) {
            char c = text.charAt(at);
            if (c == '\n' || c == '\r') {
                out.append(c);
            }
        }
        out.append(' ');
    }

    /// Leaves out the names of a document type. The entities it declares in brackets are content.
    private void doctype() {
        int end = at;
        while (end < text.length() && text.charAt(end) != '[' && text.charAt(end) != '>') {
            char c = text.charAt(end);
            int close = c == '"' || c == '\'' ? text.indexOf(c, end + 1) : -1;
            end = close < 0 ? end + 1 : close + 1;
        }
        skip(Math.min(text.length(), end + 1));
    }

    /// Text between tags. What only styles some of its words does not end it: a sentence stays one.
    private void content() {
        StringBuilder sb = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at);
            int end = c == '<' ? styleEnd() : -1;
            if (c == '<' && end < 0) {
                break;
            }
            for (int stop = end < 0 ? at + 1 : end; at < stop; at++) {
                if (end < 0 || text.charAt(at) == '\n') {
                    sb.append(text.charAt(at));
                }
            }
        }
        quoted(sb.toString());
    }

    /// The end of the tag here when it styles text, or -1. One is short, so the search is too.
    private int styleEnd() {
        int name = at + (text.startsWith("</", at) ? 2 : 1);
        int end = name;
        while (end < text.length() && end - name < 10 && (Character.isLetter(text.charAt(end)) || text.charAt(end) == ':')) {
            end++;
        }
        if (!STYLES.contains(text.substring(Math.min(name, end), end))) {
            return -1;
        }
        while (end < text.length() && end - at < 200) {
            char c = text.charAt(end++);
            if (c == '>') {
                return end;
            } else if (c == '<') {
                return -1;
            }
        }
        return -1;
    }

    /// Writes each line of `content` in quotes.
    private void quoted(String content) {
        int from = 0;
        while (from < content.length()) {
            int line = content.indexOf('\n', from);
            line = line < 0 ? content.length() : line;
            String s = content.substring(from, line);
            String t = s.trim();
            if (t.isEmpty()) {
                out.append(s);
            } else {
                int start = s.indexOf(t);
                // Android has quotes around a text to keep its spaces. Those within one are not its ends.
                String inner = t.length() > 1 && t.startsWith("\"") && t.endsWith("\"") ? t.substring(1, t.length() - 1) : t;
                out.append(s, 0, start).append('"').append(inner.replace('"', '\'')).append('"')
                        .append(s, start + t.length(), s.length());
            }
            from = line;
            if (from < content.length()) {
                out.append('\n');
                from++;
            }
        }
    }

    private void tag() {
        int name = at;
        while (at < text.length()) {
            char c = text.charAt(at);
            int close = c == '"' || c == '\'' ? text.indexOf(c, at + 1) : -1;
            if (close >= 0) {
                String value = text.substring(at + 1, close);
                at++;
                if (isName(text.substring(name, at - 1))) {
                    skip(close);
                } else {
                    out.append('"').append(value.replace('"', '\'')).append('"');
                }
                at = close + 1;
                name = at;
                continue;
            }
            out.append(c);
            at++;
            if (c == '>') {
                return;
            }
        }
    }

    /// Whether the attribute that ends `before` holds the address of a namespace, which is a name:
    /// nothing is fetched from it.
    private static boolean isName(String before) {
        String b = before.trim();
        if (!b.endsWith("=")) {
            return false;
        }
        b = b.substring(0, b.length() - 1).trim();
        int start = b.length();
        while (start > 0 && !Character.isWhitespace(b.charAt(start - 1))) {
            start--;
        }
        String n = b.substring(start);
        return "xmlns".equals(n) || n.startsWith("xmlns:") || n.endsWith(":schemaLocation")
                || n.endsWith(":noNamespaceSchemaLocation");
    }

    /// A literal that is open.
    private static final class Literal {
        /// The quotes that end it, as they are in the file.
        private final String quotes;
        /// Whether a backslash is only itself.
        private final boolean raw;
        /// The braces open in a `${...}` of it, in which there is code again; 0 outside of one.
        private int braces;

        Literal(String quotes, boolean raw) {
            this.quotes = quotes;
            this.raw = raw;
        }

        String written() {
            return quotes.replace('\'', '"');
        }
    }

    /// Python and Dart write a text in either quote. A quote of the other kind within one changes places.
    private String quotes(boolean dart) {
        Deque<Literal> open = new ArrayDeque<Literal>();
        while (at < text.length()) {
            Literal in = open.peek();
            if (in == null || in.braces > 0) {
                code(dart, open);
            } else {
                literal(dart, open);
            }
        }
        return out.toString();
    }

    private void code(boolean dart, Deque<Literal> open) {
        char c = text.charAt(at);
        int comment = dart && !unclosed && text.startsWith("/*", at) ? nestedComment() : -1;
        if (comment >= 0) {
            skip(comment);
        } else if (dart ? text.startsWith("//", at) : c == '#') {
            int end = text.indexOf('\n', at);
            end = end < 0 ? text.length() : end;
            out.append(text, at, end);
            at = end;
        } else if (c == '\'' || c == '"') {
            String three = "" + c + c + c;
            Literal l = new Literal(text.startsWith(three, at) ? three : String.valueOf(c), dart && isRaw());
            open.push(l);
            out.append(l.written());
            at += l.quotes.length();
        } else {
            if (!open.isEmpty()) {
                open.peek().braces += c == '{' ? 1 : c == '}' ? -1 : 0;
            }
            out.append(c);
            at++;
        }
    }

    private void literal(boolean dart, Deque<Literal> open) {
        Literal l = open.peek();
        char c = text.charAt(at);
        if (text.startsWith(l.quotes, at)) {
            out.append(l.written());
            at += l.quotes.length();
            open.pop();
        } else if (c == '\n' && l.quotes.length() == 1) {
            // Only three quotes hold a text of several lines.
            open.pop();
        } else if (dart && !l.raw && text.startsWith("${", at)) {
            l.braces = 1;
            out.append("${");
            at += 2;
        } else if (c == '\\' && !l.raw && at + 1 < text.length()) {
            out.append(c).append(text.charAt(at + 1));
            at += 2;
        } else {
            out.append(c == '"' && l.quotes.charAt(0) == '\'' ? '\'' : c);
            at++;
        }
    }

    /// The end of a comment, which in Dart can hold others, or -1 for one that has none.
    private int nestedComment() {
        int depth = 0;
        int i = at;
        while (i < text.length()) {
            if (text.startsWith("/*", i)) {
                depth++;
                i += 2;
            } else if (text.startsWith("*/", i)) {
                depth--;
                i += 2;
                if (depth == 0) {
                    return i;
                }
            } else {
                i++;
            }
        }
        // Rather read a comment than lose the rest of the file, and look for the end once.
        unclosed = true;
        return -1;
    }

    /// Whether the literal here is one of Dart's `r'...'`.
    private boolean isRaw() {
        return at > 0 && text.charAt(at - 1) == 'r' && (at == 1 || !Character.isJavaIdentifierPart(text.charAt(at - 2)));
    }
}
