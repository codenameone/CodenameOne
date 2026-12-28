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

/// A source file as the rules read it: every text in double quotes, whatever the language writes, and
/// markup without what is not content. No line moves, so a line's number holds in both.
///
/// Each reader goes over the characters once. A file can be generated and large.
final class SourceText {
    private final String text;
    private final StringBuilder out;
    private int at;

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
                content(end < 0 ? text.length() : end);
                at = Math.min(text.length(), at + 3);
            } else if (text.startsWith("<!DOCTYPE", at)) {
                doctype();
            } else if (text.charAt(at) == '<') {
                tag();
            } else {
                int end = text.indexOf('<', at);
                content(end < 0 ? text.length() : end);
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

    /// Text between tags, each of its lines in quotes.
    private void content(int end) {
        while (at < end) {
            int line = text.indexOf('\n', at);
            line = line < 0 || line >= end ? end : line;
            String s = text.substring(at, line);
            String t = s.trim();
            if (t.isEmpty()) {
                out.append(s);
            } else {
                int start = s.indexOf(t);
                out.append(s, 0, start).append('"').append(t).append('"').append(s, start + t.length(), s.length());
            }
            at = line;
            if (at < end) {
                out.append('\n');
                at++;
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

    /// Python and Dart write a text in either quote. A quote of the other kind within one changes places.
    private String quotes(boolean dart) {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (dart && text.startsWith("/*", at)) {
                skip(nestedComment());
            } else if (dart ? text.startsWith("//", at) : c == '#') {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                out.append(text, at, end);
                at = end;
            } else if (c == '\'' || c == '"') {
                literal(c, dart && isRaw());
            } else {
                out.append(c);
                at++;
            }
        }
        return out.toString();
    }

    /// The end of a comment, which in Dart can hold others.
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
        return i;
    }

    /// Whether the literal here is one of Dart's `r'...'`, in which a backslash is only itself.
    private boolean isRaw() {
        return at > 0 && text.charAt(at - 1) == 'r' && (at == 1 || !Character.isJavaIdentifierPart(text.charAt(at - 2)));
    }

    private void literal(char quote, boolean raw) {
        String three = "" + quote + quote + quote;
        String open = text.startsWith(three, at) ? three : String.valueOf(quote);
        String written = open.replace('\'', '"');
        out.append(written);
        at += open.length();
        while (at < text.length()) {
            char c = text.charAt(at);
            if (text.startsWith(open, at)) {
                out.append(written);
                at += open.length();
                return;
            }
            if (c == '\n' && open.length() == 1) {
                // Only three quotes hold a text of several lines.
                return;
            }
            if (c == '\\' && !raw && at + 1 < text.length()) {
                out.append(c);
                at++;
                c = text.charAt(at);
                out.append(c);
            } else {
                out.append(c == '"' && quote == '\'' ? '\'' : c);
            }
            at++;
        }
    }
}
