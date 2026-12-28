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
    /// One more than the name of the longest tag below.
    private static final int LONGEST_STYLE = "annotation".length() + 1;
    /// The tags a text of Android has within it. A `br` or `li` ends one: what follows is on a line of its own.
    private static final Set<String> STYLES = new HashSet<String>(Arrays.asList("b", "i", "u", "s", "em", "strong", "tt",
            "big", "small", "sup", "sub", "strike", "font", "xliff:g", "a", "annotation", "span", "cite", "dfn"));

    private final StringBuilder out;
    private int at;
    private boolean unclosed;
    /// How many brackets of Python are open.
    private int depth;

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
        if ("py".equals(type) || "dart".equals(type)) {
            return new SourceText(text).quotes("dart".equals(type));
        }
        return "java".equals(type) || "kt".equals(type) || "cs".equals(type) ? new SourceText(text).code(type) : text;
    }

    private String markup() {
        while (at < text.length()) {
            if (text.startsWith("<!--", at)) {
                skip(after("-->", at + 4));
            } else if (text.startsWith("<![CDATA[", at)) {
                at += "<![CDATA[".length();
                int end = text.indexOf("]]>", at);
                end = end < 0 ? text.length() : end;
                quoted(text.substring(at, end), "");
                at = Math.min(text.length(), end + 3);
            } else if (text.startsWith("<!DOCTYPE", at)) {
                doctype();
            } else if (!unclosed && text.startsWith("<?", at)) {
                int end = text.indexOf("?>", at);
                unclosed = end < 0;
                skip(end < 0 ? at : end + 2);
            } else {
                int from = at;
                content();
                if (at == from) {
                    tag();
                }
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
        StringBuilder words = new StringBuilder();
        StringBuilder values = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c != '<') {
                (words.length() == 0 && Character.isWhitespace(c) ? out : words).append(c);
                at++;
            } else if (!style(words, values)) {
                break;
            }
        }
        quoted(words.toString(), values);
    }

    /// Passes the tag here when it styles text, and adds the values of its attributes to `values`: a
    /// link's address is a text of its own. Such a tag is short, so the search for its end is too.
    private boolean style(StringBuilder words, StringBuilder values) {
        int name = at + (text.startsWith("</", at) ? 2 : 1);
        int end = name;
        while (end < text.length() && end - name < LONGEST_STYLE
                && (Character.isLetter(text.charAt(end)) || text.charAt(end) == ':')) {
            end++;
        }
        // <i18n> is no <i>.
        if (end == text.length() || !STYLES.contains(text.substring(Math.min(name, end), end))
                || " \t\r\n/>".indexOf(text.charAt(end)) < 0) {
            return false;
        }
        int kept = values.length();
        int before = end;
        StringBuilder breaks = new StringBuilder();
        char quote = 0;
        for (int stop = Math.min(text.length(), at + 2000); end < stop; end++) {
            char c = text.charAt(end);
            if (c == '\n' || c == '\r') {
                breaks.append(c);
            } else if (quote == 0 && c == '>') {
                (words.length() == 0 ? out : words).append(breaks);
                at = end + 1;
                return true;
            } else if (quote == 0 && c == '<') {
                break;
            } else if (quote == 0 && (c == '"' || c == '\'')) {
                quote = c;
                before = isName(text.substring(before, end)) ? -1 : end + 1;
            } else if (quote == c) {
                quote = 0;
                if (before > 0) {
                    values.append(" \"").append(text.substring(before, end).replace('"', '\'').replaceAll("[\r\n]+", " "))
                            .append('"');
                }
                before = end + 1;
            }
        }
        values.setLength(kept);
        return false;
    }

    /// Writes `content` as one text on its first line, then `values`, then its line breaks. A break
    /// within a text is a space on the device, so a word on a line of its own is no text of its own.
    private void quoted(String content, CharSequence values) {
        String t = content.trim();
        if (t.isEmpty()) {
            out.append(content).append(values);
            return;
        }
        int start = content.indexOf(t);
        // Android has quotes around a text to keep its spaces. Those within one are not its ends.
        String inner = t.length() > 1 && t.startsWith("\"") && t.endsWith("\"") ? t.substring(1, t.length() - 1) : t;
        out.append(content, 0, start).append('"');
        StringBuilder breaks = new StringBuilder();
        boolean folded = false;
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '\n' || c == '\r') {
                breaks.append(c);
                folded = true;
            } else if (!folded || !Character.isWhitespace(c)) {
                if (folded && !Character.isWhitespace(out.charAt(out.length() - 1))) {
                    out.append(' ');
                }
                folded = false;
                out.append(c == '"' ? '\'' : c);
            }
        }
        out.append('"').append(values).append(breaks).append(content, start + t.length(), content.length());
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
    /// Java, Kotlin and C#, which have their texts in double quotes, without the comments.
    private String code(String type) {
        while (at < text.length()) {
            char c = text.charAt(at);
            int end = at + 1;
            if (text.startsWith("//", at)) {
                end = text.indexOf('\n', at);
                at = end < 0 ? text.length() : end;
                continue;
            } else if (!unclosed && text.startsWith("/*", at)) {
                int close = "kt".equals(type) ? nestedComment() : text.indexOf("*/", at + 2) + 2;
                unclosed = close < 2;
                if (!unclosed) {
                    skip(close);
                    continue;
                }
            } else if (c == '"') {
                end = literalEnd(type);
            } else if (c == '\'' && at + 2 < text.length()) {
                // A character can be a quote.
                int close = text.indexOf('\'', at + (text.charAt(at + 1) == '\\' ? 3 : 2));
                end = close > 0 && close - at < 10 && (close == at + 2 || text.charAt(at + 1) == '\\') ? close + 1 : end;
            }
            out.append(text, at, end);
            at = end;
        }
        return out.toString();
    }

    /// The end of the text that starts here.
    private int literalEnd(String type) {
        boolean block = text.startsWith("\"\"\"", at);
        boolean verbatim = "cs".equals(type) && !block && at > 0
                && (text.charAt(at - 1) == '@' || at > 1 && text.startsWith("@$", at - 2));
        // In these a backslash is one.
        boolean raw = verbatim || block && !"java".equals(type);
        for (int i = at + (block ? 3 : 1); i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && !raw) {
                i++;
            } else if (c == '"' && verbatim && text.startsWith("\"\"", i)) {
                i++;
            } else if (c == '"' && (!block || text.startsWith("\"\"\"", i))) {
                return i + (block ? 3 : 1);
            } else if (c == '\n' && !block && !verbatim) {
                return i;
            }
        }
        return text.length();
    }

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
            at = end < 0 ? text.length() : end;
        } else if (c == '\'' || c == '"') {
            String three = "" + c + c + c;
            int doc = !dart && depth <= 0 && text.startsWith(three, at) && isStatement() ? text.indexOf(three, at + 3) : -1;
            if (doc > 0) {
                skip(doc + 3);
                // Without its space: the next one starts the line as well.
                out.setLength(out.length() - 1);
                return;
            }
            Literal l = new Literal(text.startsWith(three, at) ? three : String.valueOf(c), dart && isRaw());
            open.push(l);
            out.append(l.written());
            at += l.quotes.length();
        } else {
            if (!open.isEmpty()) {
                open.peek().braces += c == '{' ? 1 : c == '}' ? -1 : 0;
            }
            depth += "([{".indexOf(c) >= 0 ? 1 : ")]}".indexOf(c) >= 0 ? -1 : 0;
            out.append(c);
            at++;
        }
    }

    /// Whether a text of Python starts its line, so it is documentation and no value.
    private boolean isStatement() {
        int i = out.length();
        if (i > 0 && "rRuU".indexOf(out.charAt(i - 1)) >= 0) {
            i--;
        }
        while (i > 0 && (out.charAt(i - 1) == ' ' || out.charAt(i - 1) == '\t')) {
            i--;
        }
        return i == 0 || out.charAt(i - 1) == '\n' && !out.substring(Math.max(0, i - 3), i).trim().endsWith("\\");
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
