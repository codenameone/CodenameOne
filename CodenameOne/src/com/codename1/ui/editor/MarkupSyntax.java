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
package com.codename1.ui.editor;

import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Highlighting and validation for Markdown and AsciiDoc source in a `CodeEditor`.
///
/// `register()` makes both languages available to every editor; `validate` reports the
/// mistakes that change what a document means when it is rendered -- an unclosed listing
/// that swallows the rest of the file, a table row with the wrong number of cells, a
/// reference to an attribute or anchor nobody defined -- as diagnostics the editor shows
/// in its gutter.
///
/// ```java
/// String source = "= Title\n\nSome *bold* text.\n";
/// MarkupSyntax.register();
/// CodeEditor ed = new CodeEditor(MarkupSyntax.ASCIIDOC, source);
/// ed.setDiagnostics(MarkupSyntax.validate(source, MarkupSyntax.ASCIIDOC));
/// ```
public final class MarkupSyntax implements SyntaxHighlighter {
    /// The language id of Markdown.
    public static final String MARKDOWN = "markdown";

    /// The language id of AsciiDoc.
    public static final String ASCIIDOC = "asciidoc";

    private static final int NORMAL = 0;
    private static final int COMMENT_BLOCK = 2;

    // A code block's state is the fence that opened it, its length and its character, since
    // only that fence closes it.
    private static final int CODE = 4;
    private static final String FENCES = "-.+`~";

    // the state inside a block that a line of `length` times `c` opens
    private static int fenceState(char c, int length) {
        return CODE + length * FENCES.length() + FENCES.indexOf(c);
    }

    // The state a Markdown fence opens, or 0 for any other line. What follows backticks may
    // hold none: ```x``` on one line is a code span.
    private static int markdownFence(String t) {
        if (!t.startsWith("```") && !t.startsWith("~~~")) {
            return 0;
        }
        char c = t.charAt(0);
        int len = run(t, 0);
        return c == '`' && t.indexOf('`', len) >= 0 ? 0 : fenceState(c, len);
    }

    // The opening character, at least as many of them, and nothing after.
    private static boolean closesMarkdownFence(String t, int state) {
        if (t.length() == 0) {
            return false;
        }
        char c = t.charAt(0);
        int len = run(t, 0);
        return len == t.length() && FENCES.indexOf(c) == (state - CODE) % FENCES.length()
                && len >= (state - CODE) / FENCES.length();
    }

    // how many times the character at `at` stands there in a row
    private static int run(String t, int at) {
        int i = at;
        while (i < t.length() && t.charAt(i) == t.charAt(at)) {
            i++;
        }
        return i - at;
    }

    private final boolean asciidoc;

    private MarkupSyntax(boolean asciidoc) {
        this.asciidoc = asciidoc;
    }

    /// Registers the Markdown and AsciiDoc highlighters with `CodeEditor`.
    public static void register() {
        CodeEditor.registerSyntaxHighlighter(MARKDOWN, new MarkupSyntax(false));
        CodeEditor.registerSyntaxHighlighter("md", new MarkupSyntax(false));
        CodeEditor.registerSyntaxHighlighter(ASCIIDOC, new MarkupSyntax(true));
        CodeEditor.registerSyntaxHighlighter("adoc", new MarkupSyntax(true));
    }

    @Override
    public SyntaxHighlightResult tokenize(String line, int startState) {
        List<SyntaxToken> out = new ArrayList<SyntaxToken>();
        int state = startState;
        String t = line.trim();
        if (asciidoc) {
            if (state == COMMENT_BLOCK) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
                return new SyntaxHighlightResult(out, "////".equals(t) ? NORMAL : COMMENT_BLOCK);
            }
            if (state >= CODE) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.STRING));
                boolean closes = (isListingFence(t) || "```".equals(t)) && fenceState(t.charAt(0), t.length()) == state;
                return new SyntaxHighlightResult(out, closes ? NORMAL : state);
            }
            if ("////".equals(t)) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
                return new SyntaxHighlightResult(out, COMMENT_BLOCK);
            }
            String listing = listingEnd(t);
            if (listing != null) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.STRING));
                return new SyntaxHighlightResult(out, fenceState(listing.charAt(0), listing.length()));
            }
            if (t.startsWith("//")) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
            } else if (t.startsWith("=") && headingLevel(t, '=') > 0) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.KEYWORD));
            } else if (t.startsWith(":") && t.indexOf(':', 1) > 1) {
                int end = line.indexOf(':', line.indexOf(':') + 1) + 1;
                out.add(new SyntaxToken(0, end, SyntaxToken.PROPERTY));
            } else if (t.startsWith("[") && t.endsWith("]") || t.startsWith(".") && t.length() > 1
                    && t.charAt(1) != ' ' && t.charAt(1) != '.') {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.TYPE));
            } else if (t.startsWith("|===") || isDelimiter(t)) {
                out.add(new SyntaxToken(0, line.length(), SyntaxToken.NUMBER));
            } else {
                int macro = line.indexOf("::");
                if (macro > 0 && isWord(line, 0, macro)) {
                    out.add(new SyntaxToken(0, macro + 2, SyntaxToken.KEYWORD));
                }
                admonition(line, out);
                listMarker(line, out, "*-.");
                inline(line, out, '*', '_', true);
            }
            return new SyntaxHighlightResult(out, NORMAL);
        }
        if (state >= CODE) {
            out.add(new SyntaxToken(0, line.length(), SyntaxToken.STRING));
            return new SyntaxHighlightResult(out, closesMarkdownFence(t, state) ? NORMAL : state);
        }
        int fence = markdownFence(t);
        if (fence > 0) {
            out.add(new SyntaxToken(0, line.length(), SyntaxToken.STRING));
            return new SyntaxHighlightResult(out, fence);
        }
        if (t.startsWith("#")) {
            out.add(new SyntaxToken(0, line.length(), SyntaxToken.KEYWORD));
        } else if (t.startsWith(">")) {
            out.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
        } else if (t.startsWith("<!--")) {
            out.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
        } else {
            listMarker(line, out, "*-+");
            inline(line, out, '*', '_', false);
        }
        return new SyntaxHighlightResult(out, NORMAL);
    }

    private static boolean isListingFence(String t) {
        return t.length() >= 4 && (allOf(t, '-') || allOf(t, '.') || allOf(t, '+'));
    }

    // The line that closes the AsciiDoc listing this one opens, or null when it opens none. One
    // fenced by three backticks can name its language after them.
    private static String listingEnd(String t) {
        if (isListingFence(t)) {
            return t;
        }
        return t.startsWith("```") && t.indexOf('`', 3) < 0 ? "```" : null;
    }

    // Whether the << at `at` can start a cross reference: its target follows at once. `a << b`
    // is a shift, and <<< a page break.
    private static boolean opensXref(String t, int at) {
        if (at + 2 >= t.length()) {
            return false;
        }
        char c = t.charAt(at + 2);
        return Character.isLetterOrDigit(c) || "_#/.:{".indexOf(c) >= 0;
    }

    private static boolean isDelimiter(String t) {
        return t.length() >= 4 && (allOf(t, '=') || allOf(t, '*') || allOf(t, '_'));
    }

    private static boolean allOf(String t, char c) {
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) != c) {
                return false;
            }
        }
        return true;
    }

    private static int headingLevel(String t, char mark) {
        int n = 0;
        while (n < t.length() && t.charAt(n) == mark) {
            n++;
        }
        return n < t.length() && t.charAt(n) == ' ' && n <= 6 ? n : 0;
    }

    private static boolean isWord(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '-' || c == '_')) {
                return false;
            }
        }
        return to > from;
    }

    private static final String[] ADMONITIONS = {"NOTE:", "TIP:", "IMPORTANT:", "WARNING:", "CAUTION:"};

    private static void admonition(String line, List<SyntaxToken> out) {
        for (String a : ADMONITIONS) {
            if (line.startsWith(a)) {
                out.add(new SyntaxToken(0, a.length(), SyntaxToken.KEYWORD));
                return;
            }
        }
    }

    private static void listMarker(String line, List<SyntaxToken> out, String marks) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        int s = i;
        while (i < line.length() && (marks.indexOf(line.charAt(i)) >= 0 || line.charAt(i) >= '0' && line.charAt(i) <= '9')) {
            i++;
        }
        if (i > s && i < line.length() && line.charAt(i) == ' ') {
            out.add(new SyntaxToken(s, i - s, SyntaxToken.KEYWORD));
        }
    }

    /// Code spans, emphasis delimiters, links and attribute references within a line.
    private static void inline(String line, List<SyntaxToken> out, char strong, char em, boolean asciidoc) {
        int n = line.length();
        // the tokens are painted in order, so a list's marker is not marked a second time
        int from = 0;
        if (!out.isEmpty()) {
            SyntaxToken last = out.get(out.size() - 1);
            from = last.start + last.length;
        }
        // where the next closing brace is, n when there is none: found once for all the
        // opening ones before it, or a line of them is read again for each
        int brace = -1;
        boolean moreXrefs = true;
        boolean moreLinks = true;
        for (int i = from; i < n; i++) {
            char c = line.charAt(i);
            if (!asciidoc && c == '|') {
                out.add(new SyntaxToken(i, 1, SyntaxToken.NUMBER));
            } else if (c == '`') {
                int e = line.indexOf('`', i + 1);
                if (e > i) {
                    out.add(new SyntaxToken(i, e - i + 1, SyntaxToken.STRING));
                    i = e;
                }
            } else if (c == strong || c == em) {
                out.add(new SyntaxToken(i, 1, SyntaxToken.TYPE));
            } else if (asciidoc && c == '{') {
                if (brace <= i) {
                    brace = line.indexOf('}', i + 1);
                    brace = brace < 0 ? n : brace;
                }
                int e = brace;
                if (e < n && isWord(line, i + 1, e)) {
                    out.add(new SyntaxToken(i, e - i + 1, SyntaxToken.PROPERTY));
                    i = e;
                }
            } else if (asciidoc && moreXrefs && c == '<' && line.startsWith("<<", i) && opensXref(line, i)) {
                int e = line.indexOf(">>", i + 2);
                moreXrefs = e >= 0;
                if (e > i) {
                    out.add(new SyntaxToken(i, e - i + 2, SyntaxToken.PROPERTY));
                    i = e + 1;
                }
            } else if (!asciidoc && moreLinks && c == ']' && i + 1 < n && line.charAt(i + 1) == '(') {
                int e = line.indexOf(')', i + 2);
                moreLinks = e >= 0;
                if (e > i) {
                    out.add(new SyntaxToken(i + 1, e - i, SyntaxToken.PROPERTY));
                    i = e;
                }
            }
        }
    }

    /// The problems in a markup source that change how it renders.
    ///
    /// #### Parameters
    ///
    /// - `text`: the source
    ///
    /// - `language`: `#MARKDOWN` or `#ASCIIDOC`
    ///
    /// #### Returns
    ///
    /// the diagnostics, in line order
    public static List<CodeDiagnostic> validate(String text, String language) {
        List<String> lines = splitLines(text);
        List<CodeDiagnostic> out = new ArrayList<CodeDiagnostic>();
        if (ASCIIDOC.equals(language) || "adoc".equals(language)) {
            validateAsciiDoc(lines, out);
        } else {
            validateMarkdown(lines, out);
        }
        return out;
    }

    private static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<String>();
        int s = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                int e = i > s && text.charAt(i - 1) == '\r' ? i - 1 : i;
                lines.add(text.substring(s, e));
                s = i + 1;
            }
        }
        lines.add(text.substring(s));
        return lines;
    }

    private static CodeDiagnostic diag(int line, String l, String severity, String message) {
        return new CodeDiagnostic(line + 1, 1, line + 1, Math.max(2, l.length() + 1), message).setSeverity(severity);
    }

    private static void validateMarkdown(List<String> lines, List<CodeDiagnostic> out) {
        int fence = -1;
        int fenceState = 0;
        int tableCols = -1;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            String t = l.trim();
            if (fence >= 0) {
                if (closesMarkdownFence(t, fenceState)) {
                    fence = -1;
                }
                continue;
            }
            fenceState = markdownFence(t);
            if (fenceState > 0) {
                fence = i;
                continue;
            }
            if (t.startsWith("#") && headingLevel(t, '#') == 0 && t.length() > 1 && t.charAt(1) != '#') {
                out.add(diag(i, l, CodeDiagnostic.WARNING, "A heading needs a space after its '#' marks; this line is plain text"));
            }
            if (t.startsWith("|") && t.endsWith("|") && t.length() > 1) {
                int cols = countCells(t, '|');
                if (tableCols < 0) {
                    tableCols = cols;
                } else if (cols != tableCols) {
                    out.add(diag(i, l, CodeDiagnostic.ERROR, "This row has " + cols + " cells; the table has " + tableCols));
                }
            } else {
                tableCols = -1;
            }
            // what a code span holds, or a backslash escapes, is text and not markup
            t = withoutCode(t);
            if (unbalanced(t, "`")) {
                out.add(diag(i, l, CodeDiagnostic.WARNING, "Unclosed code span: the rest of the line is shown as code"));
            } else if (!allOf(t, '*') && unbalanced(t, "**")) {
                // a line of asterisks alone is a rule
                out.add(diag(i, l, CodeDiagnostic.WARNING, "Unclosed bold marker '**'"));
            }
            int link = t.indexOf("](");
            if (link >= 0 && t.indexOf(')', link) < 0) {
                out.add(diag(i, l, CodeDiagnostic.ERROR, "Link is missing its closing ')'"));
            }
            if (htmlTag(t)) {
                out.add(diag(i, l, CodeDiagnostic.WARNING, "Raw HTML is kept as text; it has no formatting in this document"));
            }
        }
        if (fence >= 0) {
            out.add(diag(fence, lines.get(fence), CodeDiagnostic.ERROR, "Code block is never closed: everything after it is code"));
        }
    }

    // The line with its code spans and escaped characters blanked. A span opened by some
    // backticks ends at as many of them.
    private static String withoutCode(String t) {
        if (t.indexOf('`') < 0 && t.indexOf('\\') < 0) {
            return t;
        }
        StringBuilder b = new StringBuilder();
        int n = t.length();
        int i = 0;
        while (i < n) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < n && !Character.isLetterOrDigit(t.charAt(i + 1))) {
                b.append("  ");
                i += 2;
                continue;
            }
            if (c != '`') {
                b.append(c);
                i++;
                continue;
            }
            int len = run(t, i);
            int close = i + len;
            while (close < n) {
                close = t.indexOf('`', close);
                if (close < 0) {
                    close = n;
                } else {
                    int r = run(t, close);
                    if (r == len) {
                        break;
                    }
                    close += r;
                }
            }
            int end = close < n ? close + len : i + len;
            for (int k = i; k < end; k++) {
                b.append(close < n ? ' ' : '`');
            }
            i = end;
        }
        return b.toString();
    }

    private static int countCells(String t, char sep) {
        int n = 0;
        for (int i = 1; i < t.length(); i++) {
            if (t.charAt(i) == sep && t.charAt(i - 1) != '\\') {
                n++;
            }
        }
        return n;
    }

    private static boolean unbalanced(String t, String mark) {
        int n = 0;
        int i = t.indexOf(mark);
        while (i >= 0) {
            n++;
            i = t.indexOf(mark, i + mark.length());
        }
        return n % 2 != 0;
    }

    private static boolean htmlTag(String t) {
        int i = t.indexOf('<');
        return i >= 0 && i + 1 < t.length() && (Character.isLetter(t.charAt(i + 1)) || t.charAt(i + 1) == '/')
                && t.indexOf('>', i) > i && !t.startsWith("<http", i);
    }

    private static final String[] BUILTIN_ATTRIBUTES = {"nbsp", "empty", "sp", "blank", "zwsp", "wj", "apos",
        "quot", "lsquo", "rsquo", "ldquo", "rdquo", "deg", "plus", "brvbar", "vbar", "amp", "lt", "gt",
        "startsb", "endsb", "caret", "asterisk", "tilde", "backslash", "backtick", "two-colons", "two-semicolons",
        "cpp", "pp", "doctitle", "imagesdir", "docdir", "docname", "toc", "author", "email", "revnumber",
        "revdate", "localdate", "docdate", "doctime", "localtime", "attribute-missing", "counter"};

    private static void validateAsciiDoc(List<String> lines, List<CodeDiagnostic> out) {
        Set<String> attrs = new HashSet<String>();
        Set<String> anchors = new HashSet<String>();
        for (String a : BUILTIN_ATTRIBUTES) {
            attrs.add(a);
        }
        // what a comment or a listing holds defines nothing
        String skipped = null;
        for (String l : lines) {
            String t = l.trim();
            if (skipped != null) {
                if (t.equals(skipped)) {
                    skipped = null;
                }
                continue;
            }
            if (listingEnd(t) != null || "////".equals(t)) {
                skipped = listingEnd(t) == null ? t : listingEnd(t);
                continue;
            }
            if (t.startsWith("//")) {
                continue;
            }
            if (t.startsWith(":") && t.indexOf(':', 1) > 1) {
                String name = t.substring(1, t.indexOf(':', 1));
                attrs.add(name.startsWith("!") ? name.substring(1) : name);
            }
            int a = t.indexOf("[[");
            if (a >= 0 && t.indexOf("]]", a) > a) {
                String id = t.substring(a + 2, t.indexOf("]]", a));
                anchors.add(id.indexOf(',') >= 0 ? id.substring(0, id.indexOf(',')) : id);
            }
            if (t.startsWith("[#") && t.indexOf(']') > 2) {
                String id = t.substring(2, t.indexOf(']'));
                int cut = id.indexOf('.') >= 0 ? id.indexOf('.') : id.indexOf(',');
                anchors.add(cut >= 0 ? id.substring(0, cut) : id);
            }
        }
        String open = null;
        int openLine = -1;
        int lastHeading = 0;
        int tableCols = -1;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            String t = l.trim();
            if (open != null) {
                if (t.equals(open)) {
                    open = null;
                    tableCols = -1;
                } else if ("|===".equals(open) && t.startsWith("|") && tableCols != 0) {
                    int cols = countCells(" " + t, '|');
                    if (tableCols < 0) {
                        tableCols = cols;
                    } else if (cols != tableCols && cols > 1) {
                        out.add(diag(i, l, CodeDiagnostic.WARNING, "This row has " + cols + " cells; the first row has "
                                + tableCols + ". Name the column count with [cols=...] if that is meant"));
                    }
                }
                if (open == null || !"|===".equals(open)) {
                    continue;
                }
                continue;
            }
            if (t.startsWith("//") && !"////".equals(t)) {
                continue;
            }
            String listing = listingEnd(t);
            if ("|===".equals(t) || listing != null || isDelimiter(t) || "////".equals(t)) {
                open = listing == null ? t : listing;
                openLine = i;
                tableCols = i > 0 && lines.get(i - 1).indexOf("cols=") >= 0 ? 0 : -1;
                continue;
            }
            int level = t.startsWith("=") ? headingLevel(t, '=') : 0;
            if (level > 0) {
                if (lastHeading > 0 && level > lastHeading + 1) {
                    out.add(diag(i, l, CodeDiagnostic.WARNING, "Section level " + lastHeading + " is skipped"));
                }
                lastHeading = level;
            }
            if (t.startsWith("include::")) {
                out.add(diag(i, l, CodeDiagnostic.INFO, "Included files are kept as this line; their content is not merged in"));
            }
            if (unbalanced(t, "`") && !t.startsWith(":")) {
                out.add(diag(i, l, CodeDiagnostic.WARNING, "Unclosed code span: the rest of the line is shown as code"));
            }
            int b = t.indexOf('{');
            int e = -1;
            while (b >= 0) {
                if (e < b) {
                    e = t.indexOf('}', b);
                    if (e < 0) {
                        break;
                    }
                }
                if (e > b + 1 && isWord(t, b + 1, e) && !attrs.contains(t.substring(b + 1, e))
                        && (b == 0 || t.charAt(b - 1) != '\\')) {
                    out.add(diag(i, l, CodeDiagnostic.WARNING, "Attribute {" + t.substring(b + 1, e) + "} is not defined in this file"));
                }
                b = t.indexOf('{', b + 1);
            }
            int x = t.indexOf("<<");
            while (x >= 0) {
                if (!opensXref(t, x)) {
                    x = t.indexOf("<<", x + 1);
                    continue;
                }
                e = t.indexOf(">>", x);
                if (e < 0) {
                    out.add(diag(i, l, CodeDiagnostic.ERROR, "Cross reference is missing its closing '>>'"));
                    break;
                }
                String ref = t.substring(x + 2, e);
                int comma = ref.indexOf(',');
                String id = comma >= 0 ? ref.substring(0, comma) : ref;
                if (id.indexOf('#') < 0 && id.indexOf(".adoc") < 0 && id.length() > 0 && !anchors.contains(id)) {
                    out.add(diag(i, l, CodeDiagnostic.INFO, "No anchor [[" + id + "]] in this file; it must be defined in another chapter"));
                }
                x = t.indexOf("<<", e);
            }
        }
        if (open != null) {
            out.add(diag(openLine, lines.get(openLine), CodeDiagnostic.ERROR,
                    "Block opened with " + open + " is never closed: everything after it is inside it"));
        }
    }
}
