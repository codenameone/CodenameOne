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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// LaTeX, read and written for `Document.Format.TEX`.
///
/// The reader understands the subset academic writing lives in: the preamble (document class,
/// title, author, date, macros), sectioning, paragraphs, emphasis, lists, quotations, verbatim
/// and listings, inline and display math (into the math model, through `TexMath`), tables,
/// figures, footnotes, labels and references, citations against a BibTeX database, and the
/// usual special characters and accents. Anything else is kept verbatim -- a raw block, or a
/// raw run inside a paragraph -- and reported as a `MarkupIssue`; nothing is dropped.
///
/// Every block read remembers the exact source it came from, so a document saved without edits
/// is written back byte for byte; an edited block is written in a canonical form that reads
/// back to the same model.
final class TexFormat {
    /// The paragraph style of raw LaTeX blocks.
    static final String RAW = "RawTeX";
    private static final int RAW_COLOR = 0x5f6b7a;
    static final TextStyle RAW_STYLE = TextStyle.DEFAULT.withFont("Monospace").withColor(RAW_COLOR);
    private static final String MONO = "Monospace";
    private static final float TEXT_WIDTH = 345;
    private static final String CITATION = "CITATION ";

    private static final String[] ARTICLE_LEVELS = {"section", "subsection", "subsubsection",
        "paragraph", "subparagraph"};
    private static final String[] BOOK_LEVELS = {"chapter", "section", "subsection",
        "subsubsection", "paragraph", "subparagraph"};
    private static final String[] MATH_ENVS = {"equation", "equation*", "align", "align*",
        "gather", "gather*", "multline", "multline*", "displaymath", "eqnarray", "eqnarray*"};

    private static final char[] ACCENTS = {'\'', '`', '^', '"', '~', 'c', 'v', 'u'};
    private static final String[] ACCENT_BASES = {"aeiouyAEIOUYcnszCNSZ", "aeiouAEIOU", "aeiouAEIOU",
        "aeiouyAEIOU", "anoANO", "cCsS", "csrzeCSRZE", "agAG"};
    private static final int[][] ACCENT_CODES = {
        {0xe1, 0xe9, 0xed, 0xf3, 0xfa, 0xfd, 0xc1, 0xc9, 0xcd, 0xd3, 0xda, 0xdd, 0x107, 0x144,
            0x15b, 0x17a, 0x106, 0x143, 0x15a, 0x179},
        {0xe0, 0xe8, 0xec, 0xf2, 0xf9, 0xc0, 0xc8, 0xcc, 0xd2, 0xd9},
        {0xe2, 0xea, 0xee, 0xf4, 0xfb, 0xc2, 0xca, 0xce, 0xd4, 0xdb},
        {0xe4, 0xeb, 0xef, 0xf6, 0xfc, 0xff, 0xc4, 0xcb, 0xcf, 0xd6, 0xdc},
        {0xe3, 0xf1, 0xf5, 0xc3, 0xd1, 0xd5},
        {0xe7, 0xc7, 0x15f, 0x15e},
        {0x10d, 0x161, 0x159, 0x17e, 0x11b, 0x10c, 0x160, 0x158, 0x17d, 0x11a},
        {0x103, 0x11f, 0x102, 0x11e}
    };
    private static final String[] SYMBOL_NAMES = {"ldots", "dots", "ss", "ae", "AE", "o", "O", "aa",
        "AA", "oe", "OE", "l", "L", "S", "P", "copyright", "textendash", "textemdash", "dag"};
    private static final int[] SYMBOL_CODES = {0x2026, 0x2026, 0xdf, 0xe6, 0xc6, 0xf8, 0xd8, 0xe5,
        0xc5, 0x153, 0x152, 0x142, 0x141, 0xa7, 0xb6, 0xa9, 0x2013, 0x2014, 0x2020};
    private static final String[] IGNORED = {"centering", "noindent", "small", "footnotesize",
        "par", "medskip", "bigskip", "smallskip", "raggedright", "normalsize"};

    private TexFormat() {
    }

    static boolean isLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /// The index of the bracket closing the one at `open` (`{`, `[` or `(`), skipping escaped
    /// braces; the length of `s` when it is not closed.
    static int matchBrace(String s, int open) {
        char o = s.charAt(open);
        char c = o == '[' ? ']' : o == '(' ? ')' : '}';
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char x = s.charAt(i);
            if (x == '\\') {
                i++;
            } else if (x == o) {
                depth++;
            } else if (x == c) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return s.length();
    }

    static Document read(String tex) {
        return read(tex, null, null);
    }

    static Document read(String tex, String bib, List<MarkupIssue> issues) {
        Reader r = new Reader(tex == null ? "" : tex, TexBib.parse(bib), bib != null);
        r.run();
        if (issues != null) {
            issues.addAll(r.issues);
        }
        Document d = new Document(r.out, null, r.title, r.ids.peek());
        d.language = Document.babelLanguage(tex);
        return bib == null ? d : d.withSources(r.bib.sources());
    }

    /// The BibTeX database `doc`'s sources describe, written over `original`: the original
    /// byte for byte while every entry is unchanged, an edited entry rewritten in place with
    /// the fields the model does not hold kept, and a new one appended.
    static String writeBib(Document doc, String original) {
        return TexBib.write(original == null ? "" : original, doc.sources);
    }

    /// A LaTeX label as a bookmark name: letters and digits kept, everything else escaped
    /// after an underscore, so that the name is a valid bookmark and decodes back exactly.
    static String bookmark(String label) {
        StringBuilder b = new StringBuilder();
        if (label.length() == 0 || !isLetter(label.charAt(0))) {
            b.append("Z_0");
        }
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (isLetter(c) || c >= '0' && c <= '9') {
                b.append(c);
            } else if (c == '_') {
                b.append("__");
            } else if (c == ':') {
                b.append("_1");
            } else if (c == '-') {
                b.append("_2");
            } else if (c == '.') {
                b.append("_3");
            } else if (c == '/') {
                b.append("_4");
            } else {
                String h = Integer.toHexString(c);
                b.append("_x");
                for (int k = h.length(); k < 4; k++) {
                    b.append('0');
                }
                b.append(h);
            }
        }
        return b.toString();
    }

    /// The label a bookmark name encodes; see `bookmark`.
    static String label(String name) {
        String s = name.startsWith("Z_0") ? name.substring(3) : name;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '_' || i + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char d = s.charAt(++i);
            if (d == '_') {
                b.append('_');
            } else if (d == '1') {
                b.append(':');
            } else if (d == '2') {
                b.append('-');
            } else if (d == '3') {
                b.append('.');
            } else if (d == '4') {
                b.append('/');
            } else if (d == 'x' && i + 4 < s.length()) {
                b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                i += 4;
            } else {
                b.append('_').append(d);
            }
        }
        return b.toString();
    }

    static Paragraph rawBlock(String id, String text) {
        return new Paragraph(id, RAW, Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 0, 0, 1, false,
                false, RichText.of(text, RAW_STYLE));
    }

    private static Paragraph para(String id, String style, String align, RichText text) {
        return new Paragraph(id, style, align, Paragraph.NO_LIST, 0, 0, 0, 0, 0, 1, false, false, text);
    }

    private static int accent(char accent, char base) {
        for (int a = 0; a < ACCENTS.length; a++) {
            if (ACCENTS[a] == accent) {
                int k = ACCENT_BASES[a].indexOf(base);
                return k < 0 ? -1 : ACCENT_CODES[a][k];
            }
        }
        return -1;
    }

    private static boolean contains(String[] all, String s) {
        for (String a : all) {
            if (a.equals(s)) {
                return true;
            }
        }
        return false;
    }

    private static int headingLevel(String name, boolean book) {
        if ("part".equals(name) || "chapter".equals(name)) {
            return 1;
        }
        String[] lv = book ? BOOK_LEVELS : ARTICLE_LEVELS;
        for (int i = 0; i < lv.length; i++) {
            if (lv[i].equals(name)) {
                return i + 1;
            }
        }
        return 0;
    }

    private static String trimEnd(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) <= ' ') {
            e--;
        }
        return s.substring(0, e);
    }

    private static float length(String v) {
        String t = v.trim();
        int i = 0;
        while (i < t.length() && (t.charAt(i) >= '0' && t.charAt(i) <= '9' || t.charAt(i) == '.')) {
            i++;
        }
        float n;
        try {
            n = i == 0 ? 1 : Float.parseFloat(t.substring(0, i));
        } catch (NumberFormatException e) {
            return 0;
        }
        String unit = t.substring(i).trim();
        if (unit.startsWith("\\")) {
            return n * TEXT_WIDTH;
        }
        if ("cm".equals(unit)) {
            return n * 28.3465f;
        }
        if ("mm".equals(unit)) {
            return n * 2.83465f;
        }
        if ("in".equals(unit)) {
            return n * 72;
        }
        return n;
    }

    private static String fmt(float f) {
        long r = Math.round(f * 1000);
        String s = String.valueOf(r / 1000) + "." + String.valueOf(1000 + r % 1000).substring(1);
        while (s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    // ================================================================== reading

    private static final class Group {
        final int start;
        final List<Block> blocks = new ArrayList<Block>();

        Group(int start) {
            this.start = start;
        }
    }

    private static final class Reader {
        final String src;
        final TexBib bib;
        final boolean hasBib;
        final Ids ids = new Ids();
        final List<Block> out = new ArrayList<Block>();
        final List<Group> groups = new ArrayList<Group>();
        final List<MarkupIssue> issues = new ArrayList<MarkupIssue>();
        final Map<String, String[]> macros = new HashMap<String, String[]>();
        final List<String> citeOrder = new ArrayList<String>();
        String title;
        String author;
        String date;
        boolean book;
        int pendingStart = -1;
        String blockId;
        List<String> labels;
        int expansions;

        Reader(String src, TexBib bib, boolean hasBib) {
            this.src = src;
            this.bib = bib;
            this.hasBib = hasBib;
        }

        void issue(String id, String message) {
            issues.add(new MarkupIssue(id, -1, -1, MarkupProfile.Feature.TEXT, message));
        }

        Group group(int start) {
            int s = pendingStart >= 0 ? pendingStart : start;
            pendingStart = -1;
            Group g = new Group(s);
            groups.add(g);
            return g;
        }

        void add(Group g, Block b) {
            g.blocks.add(b);
            out.add(b);
        }

        void run() {
            int bodyStart = 0;
            int bodyEnd = src.length();
            int bd = src.indexOf("\\begin{document}");
            if (bd >= 0) {
                int eol = src.indexOf('\n', bd);
                eol = eol < 0 ? src.length() : eol + 1;
                preamble(src.substring(0, bd));
                add(group(0), rawBlock(ids.next('p'), trimEnd(src.substring(0, eol))));
                bodyStart = eol;
                int ed = src.lastIndexOf("\\end{document}");
                if (ed >= bodyStart) {
                    bodyEnd = ed;
                }
            }
            body(bodyStart, bodyEnd);
            if (bodyEnd < src.length()) {
                add(group(bodyEnd), rawBlock(ids.next('p'), trimEnd(src.substring(bodyEnd))));
            }
            if (groups.isEmpty()) {
                return;
            }
            for (int i = 0; i < groups.size(); i++) {
                Group g = groups.get(i);
                int from = i == 0 ? 0 : g.start;
                int to = i + 1 < groups.size() ? groups.get(i + 1).start : src.length();
                MarkupSource.attach(g.blocks.get(0), Document.Format.TEX, src.substring(from, to), g.blocks.size());
                for (int k = 1; k < g.blocks.size(); k++) {
                    MarkupSource.attach(g.blocks.get(k), Document.Format.TEX, "", 0);
                }
            }
        }

        void preamble(String p) {
            String s = stripComments(p);
            int i = 0;
            while ((i = s.indexOf('\\', i)) >= 0) {
                int e = i + 1;
                while (e < s.length() && isLetter(s.charAt(e))) {
                    e++;
                }
                String name = s.substring(i + 1, e);
                if ("documentclass".equals(name)) {
                    String[] a = args(s, e, 1);
                    book = "book".equals(a[1]) || "report".equals(a[1]);
                } else if ("title".equals(name) || "author".equals(name) || "date".equals(name)) {
                    String[] a = args(s, e, 1);
                    setTitle(name, a[1]);
                } else if (isMacroDef(name)) {
                    e = defineMacro(s, i);
                }
                i = Math.max(e, i + 1);
            }
        }

        void setTitle(String name, String v) {
            if ("title".equals(name)) {
                title = v;
            } else if ("author".equals(name)) {
                author = v;
            } else {
                date = v;
            }
        }

        static boolean isMacroDef(String name) {
            return "newcommand".equals(name) || "renewcommand".equals(name)
                    || "providecommand".equals(name) || "def".equals(name);
        }

        /// Defines the macro at `at` and answers the index after the definition.
        int defineMacro(String s, int at) {
            int p = at + 1;
            while (p < s.length() && isLetter(s.charAt(p))) {
                p++;
            }
            boolean def = s.startsWith("\\def", at);
            if (p < s.length() && s.charAt(p) == '*') {
                p++;
            }
            p = skipWs(s, p);
            String name;
            if (p < s.length() && s.charAt(p) == '{') {
                int c = matchBrace(s, p);
                name = s.substring(p + 1, Math.min(c, s.length())).trim();
                p = c + 1;
            } else {
                int st = p;
                p++;
                while (p < s.length() && isLetter(s.charAt(p))) {
                    p++;
                }
                name = s.substring(st, Math.min(p, s.length()));
            }
            int argc = 0;
            p = skipWs(s, p);
            if (!def && p < s.length() && s.charAt(p) == '[') {
                int c = matchBrace(s, p);
                try {
                    argc = Integer.parseInt(s.substring(p + 1, c).trim());
                } catch (NumberFormatException e) {
                    argc = 0;
                }
                p = skipWs(s, c + 1);
                if (p < s.length() && s.charAt(p) == '[') {
                    p = skipWs(s, matchBrace(s, p) + 1);
                }
            }
            while (def && p < s.length() && s.charAt(p) != '{') {
                if (s.charAt(p) == '#') {
                    argc++;
                }
                p++;
            }
            if (p >= s.length() || s.charAt(p) != '{' || !name.startsWith("\\")) {
                return p;
            }
            int c = matchBrace(s, p);
            macros.put(name.substring(1), new String[] {String.valueOf(argc),
                    s.substring(p + 1, Math.min(c, s.length()))});
            return Math.min(s.length(), c + 1);
        }

        static int skipWs(String s, int p) {
            while (p < s.length() && s.charAt(p) <= ' ') {
                p++;
            }
            return p;
        }

        /// Reads an optional argument and `n` braced arguments after `p`; answers
        /// {optional, first, second, ..., end index}.
        static String[] args(String s, int p, int n) {
            String[] r = new String[n + 2];
            int q = skipWs(s, p);
            if (q < s.length() && s.charAt(q) == '[') {
                int c = matchBrace(s, q);
                r[0] = s.substring(q + 1, Math.min(c, s.length()));
                q = c + 1;
            }
            for (int k = 1; k <= n; k++) {
                q = skipWs(s, q);
                if (q < s.length() && s.charAt(q) == '{') {
                    int c = matchBrace(s, q);
                    r[k] = s.substring(q + 1, Math.min(c, s.length()));
                    q = Math.min(s.length(), c + 1);
                } else {
                    r[k] = "";
                }
            }
            r[n + 1] = String.valueOf(q);
            return r;
        }

        static String stripComments(String s) {
            StringBuilder b = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    b.append(c).append(s.charAt(++i));
                } else if (c == '%') {
                    while (i < s.length() && s.charAt(i) != '\n') {
                        i++;
                    }
                    b.append('\n');
                } else {
                    b.append(c);
                }
            }
            return b.toString();
        }

        String expand(String s) {
            if (macros.isEmpty()) {
                return s;
            }
            StringBuilder b = new StringBuilder(s);
            int i = 0;
            while (i < b.length()) {
                if (b.charAt(i) != '\\') {
                    i++;
                    continue;
                }
                int e = i + 1;
                while (e < b.length() && isLetter(b.charAt(e))) {
                    e++;
                }
                String[] m = e > i + 1 ? macros.get(b.substring(i + 1, e)) : null;
                if (m == null || expansions > 2000) {
                    i = Math.max(e, i + 2);
                    continue;
                }
                expansions++;
                int argc = Integer.parseInt(m[0]);
                String str = b.toString();
                String[] a = args(str, e, argc);
                int end = argc == 0 ? e : Integer.parseInt(a[argc + 1]);
                if (argc == 0 && end < str.length() && str.startsWith("{}", end)) {
                    end += 2;
                }
                String body = m[1];
                for (int k = 1; k <= argc; k++) {
                    String token = "#" + k;
                    int at;
                    while ((at = body.indexOf(token)) >= 0) {
                        body = body.substring(0, at) + a[k] + body.substring(at + 2);
                    }
                }
                b.replace(i, end, body);
            }
            return b.toString();
        }

        // -------------------------------------------------------------- blocks

        int lineEnd(int p, int to) {
            int e = src.indexOf('\n', p);
            return e < 0 || e > to ? to : e;
        }

        boolean blockStart(String t) {
            if (t.startsWith("\\begin{") || t.startsWith("\\[") || t.startsWith("$$")
                    || t.startsWith("\\maketitle") || t.startsWith("\\bibliography")) {
                return true;
            }
            if (!t.startsWith("\\")) {
                return false;
            }
            int e = 1;
            while (e < t.length() && isLetter(t.charAt(e))) {
                e++;
            }
            String n = t.substring(1, e);
            return headingLevel(n, book) > 0 || isMacroDef(n) || "title".equals(n)
                    || "author".equals(n) || "date".equals(n);
        }

        void body(int from, int to) {
            int pos = from;
            while (true) {
                while (pos < to && src.charAt(pos) <= ' ') {
                    pos++;
                }
                if (pos >= to) {
                    return;
                }
                String rest = src.substring(pos, to);
                if (rest.charAt(0) == '%') {
                    int e = pos;
                    while (e < to) {
                        int w = skipWs(src, e);
                        if (w >= to || src.charAt(w) != '%') {
                            break;
                        }
                        e = lineEnd(w, to);
                        if (e < to) {
                            e++;
                        }
                    }
                    add(group(pos), rawBlock(ids.next('p'), trimEnd(src.substring(pos, e))));
                    pos = e;
                    continue;
                }
                int end = block(pos, to, rest);
                pos = Math.max(end, pos + 1);
            }
        }

        int block(int pos, int to, String rest) {
            if (rest.startsWith("\\begin{")) {
                int c = rest.indexOf('}');
                String env = rest.substring(7, c < 0 ? 7 : c);
                int end = envEnd(rest, env);
                environment(pos, env, rest.substring(0, end), c + 1, end);
                return pos + end;
            }
            if (rest.startsWith("\\[") || rest.startsWith("$$")) {
                String close = rest.startsWith("$$") ? "$$" : "\\]";
                int c = rest.indexOf(close, 2);
                int end = c < 0 ? rest.length() : c + 2;
                Group g = group(pos);
                add(g, displayMath(rest.substring(0, end), rest.substring(2, end - (c < 0 ? 0 : 2)), false));
                return pos + end;
            }
            if (rest.startsWith("\\")) {
                int e = 1;
                while (e < rest.length() && isLetter(rest.charAt(e))) {
                    e++;
                }
                String name = rest.substring(1, e);
                int level = headingLevel(name, book);
                if (level > 0) {
                    return pos + heading(pos, rest, e, level);
                }
                if ("title".equals(name) || "author".equals(name) || "date".equals(name)) {
                    String[] a = args(rest, e, 1);
                    setTitle(name, a[1]);
                    if (pendingStart < 0) {
                        pendingStart = pos;
                    }
                    return pos + Integer.parseInt(a[2]);
                }
                if ("maketitle".equals(name)) {
                    Group g = group(pos);
                    add(g, para(ids.next('p'), "Title", Paragraph.CENTER, inlineText(title == null ? "" : title)));
                    if (author != null) {
                        add(g, para(ids.next('p'), "Subtitle", Paragraph.CENTER, inlineText(author)));
                    }
                    if (date != null) {
                        add(g, para(ids.next('p'), "Subtitle", Paragraph.CENTER, inlineText(date)));
                    }
                    return pos + e;
                }
                if (isMacroDef(name)) {
                    int end = defineMacro(rest, 0);
                    add(group(pos), rawBlock(ids.next('p'), rest.substring(0, end)));
                    return pos + end;
                }
                if (name.startsWith("bibliography")) {
                    return pos + bibliography(pos, rest);
                }
            }
            return pos + paragraph(pos, rest);
        }

        int envEnd(String rest, String env) {
            String open = "\\begin{" + env + "}";
            String close = "\\end{" + env + "}";
            if ("verbatim".equals(env) || "lstlisting".equals(env)) {
                int c = rest.indexOf(close);
                return c < 0 ? rest.length() : c + close.length();
            }
            int depth = 0;
            int i = 0;
            while (i < rest.length()) {
                if (rest.startsWith(open, i)) {
                    depth++;
                    i += open.length();
                } else if (rest.startsWith(close, i)) {
                    depth--;
                    i += close.length();
                    if (depth == 0) {
                        return i;
                    }
                } else {
                    i++;
                }
            }
            return rest.length();
        }

        void environment(int pos, String env, String whole, int innerStart, int end) {
            String closeTag = "\\end{" + env + "}";
            int innerEnd = whole.endsWith(closeTag) ? whole.length() - closeTag.length() : whole.length();
            String inner = whole.substring(Math.min(innerStart, innerEnd), innerEnd);
            Group g = group(pos);
            if ("itemize".equals(env) || "enumerate".equals(env) || "description".equals(env)) {
                list(g, inner, env, 0);
            } else if ("quote".equals(env) || "quotation".equals(env)) {
                List<String> ps = paragraphs(inner);
                for (String p : ps) {
                    add(g, styled("Quote", p));
                }
                if (ps.isEmpty()) {
                    add(g, styled("Quote", ""));
                }
            } else if ("verbatim".equals(env) || "lstlisting".equals(env)) {
                String t = inner;
                if ("lstlisting".equals(env) && t.startsWith("[")) {
                    t = t.substring(matchBrace(t, 0) + 1);
                }
                if (t.startsWith("\n")) {
                    t = t.substring(1);
                }
                if (t.endsWith("\n")) {
                    t = t.substring(0, t.length() - 1);
                }
                add(g, para(ids.next('p'), "Code", Paragraph.LEFT, RichText.of(t, TextStyle.DEFAULT.withFont(MONO))));
            } else if (contains(MATH_ENVS, env)) {
                boolean multi = !env.startsWith("equation") && !"displaymath".equals(env);
                add(g, displayMath(whole, inner, multi));
            } else if ("figure".equals(env) || "figure*".equals(env) || "table".equals(env)
                    || "table*".equals(env) || "center".equals(env)) {
                String body = inner;
                int q = skipWs(body, 0);
                if (!"center".equals(env) && q < body.length() && body.charAt(q) == '[') {
                    body = body.substring(Math.min(body.length(), matchBrace(body, q) + 1));
                }
                if (!floatEnv(g, body)) {
                    rawEnv(g, whole, env);
                }
            } else if ("tabular".equals(env)) {
                Table t = tabular(whole);
                if (t == null) {
                    rawEnv(g, whole, env);
                } else {
                    add(g, t);
                }
            } else {
                rawEnv(g, whole, env);
            }
        }

        void rawEnv(Group g, String whole, String env) {
            String id = ids.next('p');
            add(g, rawBlock(id, whole));
            issue(id, "LaTeX environment " + env + " kept verbatim");
        }

        Paragraph styled(String style, String text) {
            String id = ids.next('p');
            labels = new ArrayList<String>();
            blockId = id;
            Paragraph p = para(id, style, Paragraph.LEFT, inline(expand(text), TextStyle.DEFAULT));
            return withLabels(p);
        }

        Paragraph withLabels(Paragraph p) {
            if (labels == null || labels.isEmpty()) {
                return p;
            }
            List<String> all = new ArrayList<String>(p.bookmarks);
            all.addAll(labels);
            labels = null;
            return p.withBookmarks(all);
        }

        RichText inlineText(String s) {
            blockId = null;
            labels = null;
            return inline(expand(s), TextStyle.DEFAULT);
        }

        List<String> paragraphs(String s) {
            List<String> out = new ArrayList<String>();
            StringBuilder cur = new StringBuilder();
            int i = 0;
            while (i <= s.length()) {
                int e = s.indexOf('\n', i);
                if (e < 0) {
                    e = s.length();
                }
                String line = s.substring(i, e);
                if (line.trim().length() == 0) {
                    if (cur.toString().trim().length() > 0) {
                        out.add(cur.toString().trim());
                    }
                    cur.setLength(0);
                } else {
                    cur.append(line).append('\n');
                }
                i = e + 1;
            }
            if (cur.toString().trim().length() > 0) {
                out.add(cur.toString().trim());
            }
            return out;
        }

        int heading(int pos, String rest, int e, int level) {
            int p = e;
            boolean star = p < rest.length() && rest.charAt(p) == '*';
            if (star) {
                p++;
            }
            String cmd = rest.substring(1, e);
            String[] a = args(rest, p, 1);
            int end = Integer.parseInt(a[2]);
            String id = ids.next('p');
            blockId = id;
            labels = new ArrayList<String>();
            RichText t = inline(expand(a[1]), TextStyle.DEFAULT);
            int q = skipWs(rest, end);
            while (rest.startsWith("\\label{", q)) {
                String[] l = args(rest, q + 6, 1);
                labels.add(bookmark(l[1].trim()));
                end = Integer.parseInt(l[2]);
                q = skipWs(rest, end);
            }
            Group g = group(pos);
            Paragraph h = withLabels(para(id, "Heading" + level, Paragraph.LEFT, t));
            String[] lv = book ? BOOK_LEVELS : ARTICLE_LEVELS;
            if (star || !cmd.equals(lv[Math.min(lv.length - 1, level - 1)])) {
                h = h.withTexCommand(cmd + (star ? "*" : "") + "|" + level);
            }
            add(g, h);
            return end;
        }

        int paragraph(int pos, String rest) {
            int i = 0;
            int end = rest.length();
            boolean first = true;
            while (i < rest.length()) {
                int e = rest.indexOf('\n', i);
                if (e < 0) {
                    e = rest.length();
                }
                String line = rest.substring(i, e).trim();
                if (line.length() == 0 || !first && blockStart(line)) {
                    end = i;
                    break;
                }
                first = false;
                i = e + 1;
            }
            String text = trimEnd(rest.substring(0, Math.min(end, rest.length())));
            Group g = group(pos);
            String expanded = expand(text).trim();
            if (expanded.startsWith("\\includegraphics")) {
                String[] a = args(expanded, 16, 1);
                if (Integer.parseInt(a[2]) >= expanded.length()) {
                    add(g, picture(a));
                    return end;
                }
            }
            String id = ids.next('p');
            blockId = id;
            labels = new ArrayList<String>();
            add(g, withLabels(para(id, "Normal", Paragraph.LEFT, inline(expanded, TextStyle.DEFAULT))));
            return Math.max(end, 1);
        }

        Picture picture(String[] a) {
            float w = 0;
            float h = 0;
            if (a[0] != null) {
                String[] opts = splitTop(a[0], ',');
                for (String o : opts) {
                    int eq = o.indexOf('=');
                    if (eq < 0) {
                        continue;
                    }
                    String k = o.substring(0, eq).trim();
                    if ("width".equals(k)) {
                        w = length(o.substring(eq + 1));
                    } else if ("height".equals(k)) {
                        h = length(o.substring(eq + 1));
                    }
                }
            }
            if (w <= 0) {
                w = h > 0 ? h / 0.75f : TEXT_WIDTH / 2;
            }
            if (h <= 0) {
                h = w * 0.75f;
            }
            String file = a[1].trim();
            return Picture.linked(ids.next('i'), file.length() == 0 ? "image" : file, w, h, null);
        }

        void displayMathLabels(String body, List<String> found, StringBuilder stripped) {
            int i = 0;
            while (true) {
                int l = body.indexOf("\\label{", i);
                if (l < 0) {
                    stripped.append(body.substring(i));
                    return;
                }
                stripped.append(body.substring(i, l));
                int c = matchBrace(body, l + 6);
                found.add(bookmark(body.substring(l + 7, Math.min(c, body.length())).trim()));
                i = Math.min(body.length(), c + 1);
            }
        }

        Paragraph displayMath(String whole, String body, boolean multi) {
            String id = ids.next('p');
            List<String> found = new ArrayList<String>();
            StringBuilder stripped = new StringBuilder();
            displayMathLabels(expand(body), found, stripped);
            String m = stripped.toString();
            if (multi) {
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < m.length(); i++) {
                    char c = m.charAt(i);
                    if (c == '\\' && i + 1 < m.length() && m.charAt(i + 1) == '\\') {
                        b.append(' ');
                        i++;
                    } else if (c == '\\' && i + 1 < m.length()) {
                        b.append(c).append(m.charAt(++i));
                    } else if (c != '&') {
                        b.append(c);
                    }
                }
                m = b.toString();
            }
            Equation eq = equation(m, true, id);
            eq.texSource = whole;
            Paragraph p = para(id, "Normal", Paragraph.CENTER, RichText.of(eq, TextStyle.DEFAULT));
            return found.isEmpty() ? p : p.withBookmarks(found);
        }

        Equation equation(String tex, boolean display, String id) {
            String[] unknown = new String[1];
            Equation eq = new Equation(TexMath.parse(tex, unknown), display, true);
            if (unknown[0] != null) {
                issue(id, "LaTeX math command " + unknown[0] + " is not understood; the equation is written back as read");
            }
            return eq;
        }

        void list(Group g, String inner, String env, int level) {
            List<int[]> items = new ArrayList<int[]>();
            int depth = 0;
            int i = 0;
            while (i < inner.length()) {
                char c = inner.charAt(i);
                if (c == '\\' && inner.startsWith("\\begin{", i)) {
                    depth++;
                } else if (c == '\\' && inner.startsWith("\\end{", i)) {
                    depth--;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                } else if (c == '%') {
                    int e = inner.indexOf('\n', i);
                    i = e < 0 ? inner.length() : e;
                    continue;
                }
                if (c == '\\' && depth == 0 && inner.startsWith("\\item", i)
                        && (i + 5 >= inner.length() || !isLetter(inner.charAt(i + 5)))) {
                    items.add(new int[] {i});
                    i += 5;
                    continue;
                }
                if (c == '\\') {
                    i++;
                }
                i++;
            }
            if (items.isEmpty()) {
                String id = ids.next('p');
                add(g, rawBlock(id, inner.trim()));
                issue(id, "LaTeX list without items kept verbatim");
                return;
            }
            String head = inner.substring(0, items.get(0)[0]).trim();
            if (head.length() > 0) {
                String id = ids.next('p');
                add(g, rawBlock(id, head));
                issue(id, "LaTeX before the first item kept verbatim");
            }
            for (int k = 0; k < items.size(); k++) {
                int st = items.get(k)[0] + 5;
                int en = k + 1 < items.size() ? items.get(k + 1)[0] : inner.length();
                item(g, inner.substring(st, en), env, level);
            }
        }

        void item(Group g, String text, String env, int level) {
            String term = null;
            String t = text;
            int q = skipWs(t, 0);
            if (q < t.length() && t.charAt(q) == '[') {
                int c = matchBrace(t, q);
                term = t.substring(q + 1, Math.min(c, t.length()));
                t = t.substring(Math.min(t.length(), c + 1));
            }
            int nested = -1;
            String nestedEnv = null;
            String[] envs = {"itemize", "enumerate", "description"};
            for (String e : envs) {
                int at = t.indexOf("\\begin{" + e + "}");
                if (at >= 0 && (nested < 0 || at < nested)) {
                    nested = at;
                    nestedEnv = e;
                }
            }
            String own = nested < 0 ? t : t.substring(0, nested);
            String id = ids.next('p');
            blockId = id;
            labels = new ArrayList<String>();
            RichText rt = inline(expand(own.trim()), TextStyle.DEFAULT);
            Paragraph p;
            if ("description".equals(env)) {
                RichText termText = inline(expand(term == null ? "" : term), TextStyle.DEFAULT.withBold(true));
                RichText.Builder b = new RichText.Builder();
                b.append(termText);
                b.append(" ", TextStyle.DEFAULT);
                b.append(rt);
                p = new Paragraph(id, "Description", Paragraph.LEFT, Paragraph.NO_LIST, level, 0, 0, 0, 0, 1,
                        false, false, b.build());
            } else {
                if (term != null) {
                    issue(id, "LaTeX item label [" + term + "] is not kept when the item is edited");
                }
                String kind = "enumerate".equals(env) ? Paragraph.NUMBERED : Paragraph.BULLET;
                p = new Paragraph(id, "Normal", Paragraph.LEFT, kind, level, 1, 0, 0, 0, 1, false, false, rt);
            }
            add(g, withLabels(p));
            if (nested >= 0) {
                String sub = t.substring(nested);
                int end = envEnd(sub, nestedEnv);
                String open = "\\begin{" + nestedEnv + "}";
                String close = "\\end{" + nestedEnv + "}";
                String innerSub = sub.substring(open.length(), Math.max(open.length(), end - close.length()));
                list(g, innerSub, nestedEnv, level + 1);
                String after = sub.substring(end).trim();
                if (after.length() > 0) {
                    item(g, after, env, level);
                }
            }
        }

        boolean floatEnv(Group g, String inner) {
            String rest = inner;
            int capAt = rest.indexOf("\\caption");
            int tabAt = rest.indexOf("\\begin{tabular}");
            int imgAt = rest.indexOf("\\includegraphics");
            if (tabAt < 0 && imgAt < 0) {
                return false;
            }
            Block main;
            StringBuilder left = new StringBuilder();
            if (tabAt >= 0) {
                String sub = rest.substring(tabAt);
                int end = envEnd(sub, "tabular");
                Table t = tabular(sub.substring(0, end));
                if (t == null) {
                    return false;
                }
                main = t;
                left.append(rest.substring(0, tabAt)).append(sub.substring(end));
            } else {
                String[] a = args(rest, imgAt + 16, 1);
                main = picture(a);
                left.append(rest.substring(0, imgAt)).append(rest.substring(Integer.parseInt(a[2])));
            }
            String l = left.toString();
            Paragraph caption = null;
            int c = l.indexOf("\\caption");
            List<String> found = new ArrayList<String>();
            if (c >= 0) {
                String[] a = args(l, c + 8, 1);
                String id = ids.next('p');
                blockId = id;
                labels = new ArrayList<String>();
                caption = para(id, "Caption", Paragraph.CENTER, inline(expand(a[1]), TextStyle.DEFAULT));
                found.addAll(labels);
                l = l.substring(0, c) + l.substring(Integer.parseInt(a[3 - 1]));
            }
            int lb;
            while ((lb = l.indexOf("\\label{")) >= 0) {
                String[] a = args(l, lb + 6, 1);
                found.add(bookmark(a[1].trim()));
                l = l.substring(0, lb) + l.substring(Integer.parseInt(a[2]));
            }
            String residue = stripComments(l);
            for (String ig : IGNORED) {
                residue = removeAll(residue, "\\" + ig);
            }
            if (residue.trim().length() > 0) {
                return false;
            }
            if (!found.isEmpty() && caption == null) {
                caption = para(ids.next('p'), "Caption", Paragraph.CENTER, RichText.EMPTY);
            }
            if (caption != null && !found.isEmpty()) {
                caption = caption.withBookmarks(found);
            }
            labels = null;
            if (caption != null && capAt >= 0 && capAt < (tabAt >= 0 ? tabAt : imgAt)) {
                add(g, caption);
                add(g, main);
            } else {
                add(g, main);
                if (caption != null) {
                    add(g, caption);
                }
            }
            return true;
        }

        static String removeAll(String s, String token) {
            StringBuilder b = new StringBuilder();
            int i = 0;
            while (true) {
                int at = s.indexOf(token, i);
                if (at < 0) {
                    b.append(s.substring(i));
                    return b.toString();
                }
                int after = at + token.length();
                if (after < s.length() && isLetter(s.charAt(after))) {
                    b.append(s.substring(i, after));
                    i = after;
                    continue;
                }
                b.append(s.substring(i, at));
                i = after;
            }
        }

        static String[] splitTop(String s, char sep) {
            List<String> out = new ArrayList<String>();
            int depth = 0;
            int st = 0;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\') {
                    i++;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                } else if (c == sep && depth == 0) {
                    out.add(s.substring(st, i));
                    st = i + 1;
                }
            }
            out.add(s.substring(st));
            return out.toArray(new String[out.size()]);
        }

        Table tabular(String whole) {
            String open = "\\begin{tabular}";
            String close = "\\end{tabular}";
            if (!whole.startsWith(open)) {
                return null;
            }
            int p = skipWs(whole, open.length());
            if (p < whole.length() && whole.charAt(p) == '[') {
                p = matchBrace(whole, p) + 1;
            }
            String[] spec = args(whole, p, 1);
            int bodyStart = Integer.parseInt(spec[2]);
            int bodyEnd = whole.endsWith(close) ? whole.length() - close.length() : whole.length();
            List<String> aligns = columnAligns(spec[1]);
            String body = stripComments(whole.substring(Math.min(bodyStart, bodyEnd), bodyEnd));
            List<String> rows = new ArrayList<String>();
            int depth = 0;
            int st = 0;
            for (int i = 0; i < body.length(); i++) {
                char c = body.charAt(i);
                if (c == '\\' && i + 1 < body.length() && body.charAt(i + 1) == '\\' && depth == 0) {
                    rows.add(body.substring(st, i));
                    i += 2;
                    int q = skipWs(body, i);
                    if (q < body.length() && body.charAt(q) == '[') {
                        i = matchBrace(body, q) + 1;
                    }
                    st = i;
                    i--;
                } else if (c == '\\') {
                    i++;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
            }
            rows.add(body.substring(Math.min(st, body.length())));
            int header = 0;
            List<List<String>> cells = new ArrayList<List<String>>();
            for (String r : rows) {
                String[] stripped = stripRules(r);
                if ("rule".equals(stripped[1]) && cells.size() == 1) {
                    header = 1;
                }
                String t = stripped[0].trim();
                if (t.length() == 0) {
                    continue;
                }
                List<String> row = new ArrayList<String>();
                for (String cell : splitTop(t, '&')) {
                    row.add(cell.trim());
                }
                cells.add(row);
            }
            if (cells.isEmpty()) {
                return null;
            }
            int cols = aligns.size();
            for (List<String> row : cells) {
                int w = 0;
                for (String cell : row) {
                    w += span(cell);
                }
                cols = Math.max(cols, w);
            }
            String tableId = ids.next('t');
            List<List<List<Block>>> grid = new ArrayList<List<List<Block>>>();
            List<Table.Merge> merges = new ArrayList<Table.Merge>();
            for (int r = 0; r < cells.size(); r++) {
                List<List<Block>> row = new ArrayList<List<Block>>();
                for (String cell : cells.get(r)) {
                    int n = span(cell);
                    String text = cell;
                    String align = row.size() < aligns.size() ? aligns.get(row.size()) : Paragraph.LEFT;
                    if (n > 1 || cell.startsWith("\\multicolumn")) {
                        String[] a = args(cell, 12, 3);
                        text = a[3];
                        List<String> al = columnAligns(a[2]);
                        align = al.isEmpty() ? align : al.get(0);
                        if (n > 1) {
                            merges.add(new Table.Merge(r, row.size(), 1, n));
                        }
                    }
                    String id = ids.next('p');
                    blockId = id;
                    labels = null;
                    List<Block> c = new ArrayList<Block>();
                    c.add(para(id, "Normal", align, inline(expand(text), TextStyle.DEFAULT)));
                    row.add(c);
                    for (int k = 1; k < n; k++) {
                        List<Block> e = new ArrayList<Block>();
                        e.add(para(ids.next('p'), "Normal", align, RichText.EMPTY));
                        row.add(e);
                    }
                }
                while (row.size() < cols) {
                    List<Block> e = new ArrayList<Block>();
                    String align = row.size() < aligns.size() ? aligns.get(row.size()) : Paragraph.LEFT;
                    e.add(para(ids.next('p'), "Normal", align, RichText.EMPTY));
                    row.add(e);
                }
                grid.add(row);
            }
            return new Table(tableId, grid, merges.isEmpty() ? null : merges, header);
        }

        static int span(String cell) {
            if (!cell.startsWith("\\multicolumn")) {
                return 1;
            }
            String[] a = args(cell, 12, 1);
            try {
                return Math.max(1, Integer.parseInt(a[1].trim()));
            } catch (NumberFormatException e) {
                return 1;
            }
        }

        /// Removes rule commands from a row; answers {row text, "rule" when a rule came first}.
        static String[] stripRules(String r) {
            String[] rules = {"\\hline", "\\toprule", "\\midrule", "\\bottomrule", "\\cline",
                "\\cmidrule"};
            String t = r;
            boolean leading = false;
            boolean again = true;
            while (again) {
                again = false;
                String s = t.trim();
                for (String rule : rules) {
                    if (s.startsWith(rule)) {
                        int p = rule.length();
                        if (p < s.length() && s.charAt(p) == '(') {
                            p = matchBrace(s, p) + 1;
                        }
                        if (("\\cline".equals(rule) || "\\cmidrule".equals(rule)) && p < s.length()) {
                            int q = skipWs(s, p);
                            if (q < s.length() && s.charAt(q) == '{') {
                                p = matchBrace(s, q) + 1;
                            }
                        } else if (!"\\cline".equals(rule) && !"\\cmidrule".equals(rule)) {
                            leading |= !"\\toprule".equals(rule) && !"\\bottomrule".equals(rule);
                        }
                        t = s.substring(Math.min(p, s.length()));
                        again = true;
                        break;
                    }
                }
            }
            return new String[] {t, leading ? "rule" : ""};
        }

        static List<String> columnAligns(String spec) {
            List<String> out = new ArrayList<String>();
            for (int i = 0; i < spec.length(); i++) {
                char c = spec.charAt(i);
                if (c == 'l' || c == 'X') {
                    out.add(Paragraph.LEFT);
                } else if (c == 'c') {
                    out.add(Paragraph.CENTER);
                } else if (c == 'r') {
                    out.add(Paragraph.RIGHT);
                } else if (c == 'p' || c == 'm' || c == 'b') {
                    out.add(Paragraph.LEFT);
                    int q = i + 1;
                    if (q < spec.length() && spec.charAt(q) == '{') {
                        i = matchBrace(spec, q);
                    }
                } else if (c == '@' || c == '>' || c == '<' || c == '!') {
                    int q = i + 1;
                    if (q < spec.length() && spec.charAt(q) == '{') {
                        i = matchBrace(spec, q);
                    }
                }
            }
            return out;
        }

        int bibliography(int pos, String rest) {
            int end = 0;
            String name = "";
            String styleName = "plain";
            while (true) {
                int q = skipWs(rest, end);
                if (!rest.startsWith("\\bibliography", q)) {
                    break;
                }
                int e = q + 13;
                boolean style = rest.startsWith("style", e);
                if (style) {
                    e += 5;
                }
                String[] a = args(rest, e, 1);
                if (!style) {
                    name = a[1];
                } else {
                    styleName = a[1];
                }
                end = Integer.parseInt(a[2]);
            }
            Group g = group(pos);
            if (!hasBib) {
                String id = ids.next('p');
                add(g, rawBlock(id, rest.substring(0, end).trim()));
                issue(id, "No BibTeX database was supplied for " + name);
                return end;
            }
            String hid = ids.next('p');
            add(g, para(hid, "Heading1", Paragraph.LEFT, RichText.of("References")));
            for (int i = 0; i < citeOrder.size(); i++) {
                String key = citeOrder.get(i);
                TexBib.Entry e = bib.get(key);
                String id = ids.next('p');
                blockId = id;
                labels = null;
                RichText t = inline("[" + (i + 1) + "] " + (e == null ? key : TexBib.format(e)), TextStyle.DEFAULT);
                List<String> bm = new ArrayList<String>();
                bm.add(bookmark("cite:" + key));
                add(g, para(id, "Bibliography", Paragraph.LEFT, t).withBookmarks(bm)
                        .withTexCommand("\\bibliographystyle{" + styleName + "}\n\\bibliography{" + name + "}"));
            }
            return end;
        }

        // -------------------------------------------------------------- inline

        RichText inline(String s, TextStyle base) {
            RichText.Builder b = new RichText.Builder();
            StringBuilder buf = new StringBuilder();
            parseInline(s, base, b, buf, new boolean[] {true});
            flush(b, buf, base);
            RichText r = b.build();
            String plain = r.plainText();
            int end = plain.length();
            while (end > 0 && plain.charAt(end - 1) == ' ') {
                end--;
            }
            return end < plain.length() ? r.substring(0, end) : r;
        }

        static void flush(RichText.Builder b, StringBuilder buf, TextStyle style) {
            if (buf.length() > 0) {
                b.append(buf.toString(), style);
                buf.setLength(0);
            }
        }

        void text(RichText.Builder b, StringBuilder buf, TextStyle style, TextStyle cur, String t, boolean[] space) {
            if (!cur.equals(style)) {
                flush(b, buf, cur);
            }
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                if (c == ' ') {
                    if (space[0]) {
                        continue;
                    }
                    space[0] = true;
                } else {
                    space[0] = false;
                }
                buf.append(c);
            }
        }

        void object(RichText.Builder b, StringBuilder buf, TextStyle style, Inline o, boolean[] space) {
            flush(b, buf, style);
            b.append(o, style);
            space[0] = false;
        }

        void raw(RichText.Builder b, StringBuilder buf, TextStyle style, String t, boolean[] space) {
            flush(b, buf, style);
            b.append(t, RAW_STYLE);
            space[0] = false;
            issue(blockId, "LaTeX " + t + " kept verbatim");
        }

        /// Parses inline LaTeX into `b`, the pending text of style `style` collecting in `buf`.
        void parseInline(String s, TextStyle style, RichText.Builder b, StringBuilder buf, boolean[] space) {
            int i = 0;
            int n = s.length();
            while (i < n) {
                char c = s.charAt(i);
                if (c == '%') {
                    int e = s.indexOf('\n', i);
                    i = e < 0 ? n : skipWs(s, e + 1);
                    continue;
                }
                if (c == '\n' || c == '\t' || c == '\r' || c == ' ') {
                    text(b, buf, style, style, " ", space);
                    i++;
                    continue;
                }
                if (c == '~') {
                    text(b, buf, style, style, String.valueOf((char) 0xa0), space);
                    i++;
                    continue;
                }
                if (c == '-') {
                    if (s.startsWith("---", i)) {
                        text(b, buf, style, style, String.valueOf((char) 0x2014), space);
                        i += 3;
                    } else if (s.startsWith("--", i)) {
                        text(b, buf, style, style, String.valueOf((char) 0x2013), space);
                        i += 2;
                    } else {
                        text(b, buf, style, style, "-", space);
                        i++;
                    }
                    continue;
                }
                if (c == '`') {
                    boolean dbl = s.startsWith("``", i);
                    text(b, buf, style, style, String.valueOf((char) (dbl ? 0x201c : 0x2018)), space);
                    i += dbl ? 2 : 1;
                    continue;
                }
                if (c == '\'' && s.startsWith("''", i)) {
                    text(b, buf, style, style, String.valueOf((char) 0x201d), space);
                    i += 2;
                    continue;
                }
                if (c == '$') {
                    boolean dbl = s.startsWith("$$", i);
                    int from = i + (dbl ? 2 : 1);
                    int close = findDollar(s, from, dbl);
                    String body = s.substring(from, close);
                    int end = Math.min(n, close + (dbl ? 2 : 1));
                    math(b, buf, style, s.substring(i, end), body, dbl, space);
                    i = end;
                    continue;
                }
                if (c == '{') {
                    int close = matchBrace(s, i);
                    flush(b, buf, style);
                    String inner = s.substring(i + 1, Math.min(close, n));
                    parseInline(inner, groupStyle(inner, style), b, buf, space);
                    flush(b, buf, groupStyle(inner, style));
                    i = Math.min(n, close + 1);
                    continue;
                }
                if (c == '}') {
                    i++;
                    continue;
                }
                if (c != '\\') {
                    text(b, buf, style, style, String.valueOf(c), space);
                    i++;
                    continue;
                }
                i = command(s, i, style, b, buf, space);
            }
        }

        static int findDollar(String s, int from, boolean dbl) {
            for (int k = from; k < s.length(); k++) {
                char c = s.charAt(k);
                if (c == '\\') {
                    k++;
                } else if (c == '$' && (!dbl || s.startsWith("$$", k))) {
                    return k;
                }
            }
            return s.length();
        }

        static TextStyle groupStyle(String inner, TextStyle style) {
            String t = inner.trim();
            if (t.startsWith("\\bf") && (t.length() == 3 || !isLetter(t.charAt(3)))) {
                return style.withBold(true);
            }
            if ((t.startsWith("\\it") || t.startsWith("\\em")) && (t.length() == 3 || !isLetter(t.charAt(3)))) {
                return style.withItalic(true);
            }
            if (t.startsWith("\\tt") && (t.length() == 3 || !isLetter(t.charAt(3)))) {
                return style.withFont(MONO);
            }
            return style;
        }

        void math(RichText.Builder b, StringBuilder buf, TextStyle style, String whole, String body, boolean display, boolean[] space) {
            Equation eq = equation(expand(body), display, blockId);
            eq.texSource = whole;
            object(b, buf, style, eq, space);
        }

        int command(String s, int i, TextStyle style, RichText.Builder b, StringBuilder buf, boolean[] space) {
            int n = s.length();
            if (i + 1 >= n) {
                text(b, buf, style, style, "\\", space);
                return n;
            }
            char d = s.charAt(i + 1);
            if (!isLetter(d)) {
                if (d == '\\') {
                    text(b, buf, style, style, "\n", space);
                    space[0] = true;
                    int q = i + 2;
                    int w = skipWs(s, q);
                    if (w < n && s.charAt(w) == '[') {
                        q = matchBrace(s, w) + 1;
                    }
                    return q;
                }
                if (d == '(' || d == '[') {
                    String close = d == '(' ? "\\)" : "\\]";
                    int c = s.indexOf(close, i + 2);
                    int end = c < 0 ? n : c + 2;
                    math(b, buf, style, s.substring(i, end), s.substring(i + 2, c < 0 ? n : c), d == '[', space);
                    return end;
                }
                if (accent(d, 'a') >= 0 || d == '\'' || d == '`' || d == '^' || d == '"' || d == '~') {
                    return accented(s, i, i + 2, d, style, b, buf, space);
                }
                if (d == ',') {
                    text(b, buf, style, style, String.valueOf((char) 0x2009), space);
                    return i + 2;
                }
                if (d == ' ') {
                    text(b, buf, style, style, " ", space);
                    return i + 2;
                }
                if ("%$&#_{}".indexOf(d) >= 0) {
                    text(b, buf, style, style, String.valueOf(d), space);
                    return i + 2;
                }
                raw(b, buf, style, s.substring(i, i + 2), space);
                return i + 2;
            }
            int e = i + 1;
            while (e < n && isLetter(s.charAt(e))) {
                e++;
            }
            String name = s.substring(i + 1, e);
            if (name.length() == 1 && "cvu".indexOf(name.charAt(0)) >= 0) {
                return accented(s, i, e, name.charAt(0), style, b, buf, space);
            }
            TextStyle st = null;
            if ("emph".equals(name) || "textit".equals(name) || "textsl".equals(name)) {
                st = style.withItalic(true);
            } else if ("textbf".equals(name)) {
                st = style.withBold(true);
            } else if ("texttt".equals(name)) {
                st = style.withFont(MONO);
            } else if ("textsc".equals(name)) {
                st = style.withEffect(TextStyle.SMALL_CAPS, true);
            } else if ("underline".equals(name)) {
                st = style.withUnderline(true);
            } else if ("textsuperscript".equals(name)) {
                st = style.withScript(TextStyle.SUPERSCRIPT);
            } else if ("textsubscript".equals(name)) {
                st = style.withScript(TextStyle.SUBSCRIPT);
            } else if ("textrm".equals(name) || "textnormal".equals(name) || "mbox".equals(name)) {
                st = style;
            }
            if (st != null) {
                String[] a = args(s, e, 1);
                flush(b, buf, style);
                parseInline(a[1], st, b, buf, space);
                flush(b, buf, st);
                return Integer.parseInt(a[2]);
            }
            if ("bf".equals(name) || "it".equals(name) || "em".equals(name) || "tt".equals(name)) {
                return skipWs(s, e);
            }
            if ("footnote".equals(name)) {
                String[] a = args(s, e, 1);
                String saveId = blockId;
                List<String> saveLabels = labels;
                String pid = ids.next('p');
                blockId = pid;
                labels = null;
                Paragraph np = para(pid, "FootnoteText", Paragraph.LEFT, inline(a[1], TextStyle.DEFAULT));
                blockId = saveId;
                labels = saveLabels;
                List<Block> nb = new ArrayList<Block>();
                nb.add(np);
                object(b, buf, style, new Note(ids.next('n'), Note.FOOTNOTE, null, nb), space);
                return Integer.parseInt(a[2]);
            }
            if ("label".equals(name)) {
                String[] a = args(s, e, 1);
                if (labels != null) {
                    labels.add(bookmark(a[1].trim()));
                    return Integer.parseInt(a[2]);
                }
                raw(b, buf, style, s.substring(i, Integer.parseInt(a[2])), space);
                return Integer.parseInt(a[2]);
            }
            if ("ref".equals(name) || "pageref".equals(name) || "eqref".equals(name) || "autoref".equals(name)) {
                String[] a = args(s, e, 1);
                String bm = bookmark(a[1].trim());
                if ("eqref".equals(name)) {
                    text(b, buf, style, style, "(", space);
                }
                object(b, buf, style, Bookmarks.reference(bm, "pageref".equals(name) ? Bookmarks.PAGE
                        : Bookmarks.NUMBER), space);
                if ("eqref".equals(name)) {
                    text(b, buf, style, style, ")", space);
                }
                return Integer.parseInt(a[2]);
            }
            if ("cite".equals(name) || "citep".equals(name) || "citet".equals(name)) {
                String[] a = args(s, e, 1);
                int end = Integer.parseInt(a[2]);
                if (a[0] != null || !"cite".equals(name)) {
                    raw(b, buf, style, s.substring(i, end), space);
                    return end;
                }
                object(b, buf, style, cite(a[1]), space);
                return end;
            }
            if ("url".equals(name)) {
                String[] a = args(s, e, 1);
                text(b, buf, style.withLink(a[1]), style, a[1], space);
                flush(b, buf, style.withLink(a[1]));
                return Integer.parseInt(a[2]);
            }
            if ("href".equals(name) || "hyperref".equals(name)) {
                String[] a = args(s, e, "href".equals(name) ? 2 : 1);
                String link = "href".equals(name) ? a[1] : "#" + bookmark(a[0] == null ? "" : a[0]);
                String label = "href".equals(name) ? a[2] : a[1];
                TextStyle ls = style.withLink(link);
                flush(b, buf, style);
                parseInline(label, ls, b, buf, space);
                flush(b, buf, ls);
                return Integer.parseInt(a["href".equals(name) ? 3 : 2]);
            }
            if ("includegraphics".equals(name)) {
                String[] a = args(s, e, 1);
                object(b, buf, style, picture(a), space);
                return Integer.parseInt(a[2]);
            }
            if ("verb".equals(name) && e < n) {
                char delim = s.charAt(e);
                int close = s.indexOf(delim, e + 1);
                close = close < 0 ? n : close;
                text(b, buf, style.withFont(MONO), style, s.substring(e + 1, close), space);
                flush(b, buf, style.withFont(MONO));
                return Math.min(n, close + 1);
            }
            for (int k = 0; k < SYMBOL_NAMES.length; k++) {
                if (SYMBOL_NAMES[k].equals(name)) {
                    int end = e;
                    if (s.startsWith("{}", end)) {
                        end += 2;
                    } else if (end < n && s.charAt(end) == ' ') {
                        end++;
                    }
                    text(b, buf, style, style, String.valueOf((char) SYMBOL_CODES[k]), space);
                    return end;
                }
            }
            if ("textbackslash".equals(name) || "textasciitilde".equals(name) || "textasciicircum".equals(name)) {
                int end = s.startsWith("{}", e) ? e + 2 : e;
                text(b, buf, style, style, "textbackslash".equals(name) ? "\\"
                        : "textasciitilde".equals(name) ? "~" : "^", space);
                return end;
            }
            if (contains(IGNORED, name)) {
                return e;
            }
            int end = e;
            while (end < n) {
                char x = s.charAt(end);
                if (x == '{' || x == '[') {
                    end = Math.min(n, matchBrace(s, end) + 1);
                } else if (x == '*' && end == e) {
                    end++;
                } else {
                    break;
                }
            }
            raw(b, buf, style, s.substring(i, end), space);
            return end;
        }

        int accented(String s, int start, int p, char acc, TextStyle style, RichText.Builder b, StringBuilder buf, boolean[] space) {
            int q = p;
            char base;
            int end;
            if (q < s.length() && s.charAt(q) == ' ' && isLetter(acc)) {
                q++;
            }
            if (q < s.length() && s.charAt(q) == '{') {
                int close = matchBrace(s, q);
                String inner = s.substring(q + 1, Math.min(close, s.length())).trim();
                base = "\\i".equals(inner) ? 'i' : inner.length() == 1 ? inner.charAt(0) : 0;
                end = Math.min(s.length(), close + 1);
            } else if (q < s.length()) {
                base = s.charAt(q);
                end = q + 1;
                if (base == '\\' && s.startsWith("\\i", q)) {
                    base = 'i';
                    end = q + 2;
                }
            } else {
                base = 0;
                end = q;
            }
            int code = base == 0 ? -1 : accent(acc, base);
            if (code < 0) {
                raw(b, buf, style, s.substring(start, end), space);
            } else {
                text(b, buf, style, style, String.valueOf((char) code), space);
            }
            return end;
        }

        Field cite(String keys) {
            String[] all = splitTop(keys, ',');
            StringBuilder result = new StringBuilder("[");
            StringBuilder clean = new StringBuilder();
            for (int k = 0; k < all.length; k++) {
                String key = all[k].trim();
                if (k > 0) {
                    result.append(", ");
                    clean.append(',');
                }
                clean.append(key);
                if (!hasBib || bib.get(key) == null) {
                    result.append('?');
                    issue(blockId, "Citation " + key + " is not in the BibTeX database");
                    continue;
                }
                int at = citeOrder.indexOf(key);
                if (at < 0) {
                    citeOrder.add(key);
                    at = citeOrder.size() - 1;
                }
                result.append(at + 1);
            }
            result.append(']');
            return new Field(CITATION + clean, result.toString(), false);
        }
    }

    // ================================================================== writing

    static String write(Document d) {
        Writer w = new Writer(d);
        return w.run();
    }

    private static final class Writer {
        final List<Block> blocks;
        final StringBuilder o = new StringBuilder(); //NOPMD AvoidStringBufferField - a writer lives for one write
        final List<String> open = new ArrayList<String>();
        boolean book;
        boolean skipParen;

        Writer(Document d) {
            blocks = d.blocks;
        }

        static MarkupSource markup(Block b) {
            MarkupSource m = null;
            if (b instanceof Paragraph) {
                m = ((Paragraph) b).markup;
            } else if (b instanceof Table) {
                m = ((Table) b).markup;
            } else if (b instanceof Picture) {
                m = ((Picture) b).markup;
            }
            return m != null && m.format == Document.Format.TEX ? m : null;
        }

        boolean intact(int i, MarkupSource m) {
            if (m.span < 1 || i + m.span > blocks.size()) {
                return false;
            }
            for (int k = 1; k < m.span; k++) {
                MarkupSource c = markup(blocks.get(i + k));
                if (c == null || c.span != 0) {
                    return false;
                }
            }
            return true;
        }

        String run() {
            boolean wrapped = false;
            for (Block b : blocks) {
                wrapped |= markup(b) != null;
                if (MarkupProfile.isRaw(b)) {
                    String t = ((Paragraph) b).text.plainText();
                    wrapped |= t.indexOf("\\begin{document}") >= 0;
                    if (t.indexOf("\\documentclass") >= 0) {
                        book = t.indexOf("{book}") >= 0 || t.indexOf("{report}") >= 0;
                    }
                }
            }
            if (!wrapped) {
                o.append("\\documentclass{article}\n\\usepackage[utf8]{inputenc}\n")
                        .append("\\usepackage{amsmath}\n\\usepackage{graphicx}\n\\usepackage{booktabs}\n")
                        .append("\\usepackage{hyperref}\n\n\\begin{document}\n\n");
            }
            int i = 0;
            while (i < blocks.size()) {
                Block b = blocks.get(i);
                MarkupSource m = markup(b);
                if (m != null && intact(i, m)) {
                    closeAll();
                    if (o.length() > 0 && o.charAt(o.length() - 1) != '\n') {
                        o.append('\n');
                    }
                    o.append(m.text);
                    i += m.span;
                    continue;
                }
                i = canonical(i);
            }
            closeAll();
            if (!wrapped) {
                separate();
                o.append("\\end{document}\n");
            }
            return o.toString();
        }

        void separate() {
            if (o.length() == 0) {
                return;
            }
            if (o.charAt(o.length() - 1) != '\n') {
                o.append('\n');
            }
            if (o.length() < 2 || o.charAt(o.length() - 2) != '\n') {
                o.append('\n');
            }
        }

        void closeTo(int depth) {
            while (open.size() > depth) {
                String env = open.remove(open.size() - 1);
                indent(open.size());
                o.append("\\end{").append(env).append("}\n");
            }
        }

        void closeAll() {
            if (!open.isEmpty()) {
                closeTo(0);
                o.append('\n');
            }
        }

        void indent(int n) {
            for (int k = 0; k < n; k++) {
                o.append("  ");
            }
        }

        void env(String name, int level) {
            if (open.size() > level + 1) {
                closeTo(level + 1);
            }
            if (open.size() == level + 1 && !open.get(level).equals(name)) {
                closeTo(level);
            }
            if (open.isEmpty()) {
                separate();
            }
            while (open.size() < level + 1) {
                indent(open.size());
                o.append("\\begin{").append(name).append("}\n");
                open.add(name);
            }
        }

        int canonical(int i) {
            Block b = blocks.get(i);
            Block next = i + 1 < blocks.size() ? blocks.get(i + 1) : null;
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if (!Paragraph.NO_LIST.equals(p.list) || "Description".equals(p.style)) {
                    String name = "Description".equals(p.style) ? "description"
                            : Paragraph.NUMBERED.equals(p.list) ? "enumerate" : "itemize";
                    env(name, Math.max(0, p.listLevel));
                    indent(open.size());
                    o.append("\\item");
                    RichText t = p.text;
                    if ("description".equals(name)) {
                        int termEnd = 0;
                        while (termEnd < t.length() && t.styleAt(termEnd).bold) {
                            termEnd++;
                        }
                        o.append('[').append(runs(t.substring(0, termEnd), true)).append(']');
                        t = t.substring(termEnd, t.length());
                    }
                    o.append(' ').append(runs(t, false).trim()).append(labels(p)).append('\n');
                    return i + 1;
                }
                if ("Quote".equals(p.style)) {
                    if (open.size() != 1 || !"quote".equals(open.get(0))) {
                        closeAll();
                        env("quote", 0);
                    } else {
                        o.append('\n');
                    }
                    o.append(runs(p.text, false)).append(labels(p)).append('\n');
                    return i + 1;
                }
            }
            closeAll();
            separate();
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if ("Caption".equals(p.style) && (next instanceof Table || next instanceof Picture)) {
                    floating(next, p, true);
                    return i + 2;
                }
                paragraph(p, next, i);
                if ("Title".equals(p.style)) {
                    int k = i + 1;
                    String[] who = {"author", "date"};
                    int w = 0;
                    while (k < blocks.size() && w < 2 && blocks.get(k) instanceof Paragraph
                            && "Subtitle".equals(((Paragraph) blocks.get(k)).style)) {
                        o.append('\\').append(who[w++]).append('{')
                                .append(runs(((Paragraph) blocks.get(k)).text, false)).append("}\n");
                        k++;
                    }
                    o.append("\\maketitle\n\n");
                    return k;
                }
                return i + 1;
            }
            if (b instanceof Table || b instanceof Picture) {
                boolean cap = next instanceof Paragraph && "Caption".equals(((Paragraph) next).style);
                floating(b, cap ? (Paragraph) next : null, false);
                return i + (cap ? 2 : 1);
            }
            return i + 1;
        }

        void floating(Block main, Paragraph caption, boolean captionFirst) {
            if (caption == null) {
                block(main);
                o.append('\n');
                return;
            }
            boolean table = main instanceof Table;
            o.append("\\begin{").append(table ? "table" : "figure").append("}[h]\n\\centering\n");
            if (captionFirst) {
                caption(caption);
            }
            block(main);
            if (!captionFirst) {
                caption(caption);
            }
            o.append("\\end{").append(table ? "table" : "figure").append("}\n\n");
        }

        void caption(Paragraph c) {
            if (c.text.length() > 0) {
                o.append("\\caption{").append(runs(c.text, false)).append("}\n");
            }
            for (String bm : c.bookmarks) {
                o.append("\\label{").append(label(bm)).append("}\n");
            }
        }

        void block(Block b) {
            if (b instanceof Table) {
                table((Table) b);
            } else {
                o.append(graphic((Picture) b)).append('\n');
            }
        }

        static String graphic(Picture p) {
            StringBuilder g = new StringBuilder("\\includegraphics[width=");
            if (p.width <= TEXT_WIDTH) {
                g.append(fmt(p.width / TEXT_WIDTH)).append("\\textwidth");
            } else {
                g.append(fmt(p.width)).append("pt");
            }
            if (Math.abs(p.height - p.width * 0.75f) > 0.5f) {
                g.append(",height=").append(fmt(p.height)).append("pt");
            }
            String src = p.source != null && p.source.length() > 0 && p.isLinked() ? p.source : p.id + ".png";
            return g.append("]{").append(src).append('}').toString();
        }

        static String labels(Paragraph p) {
            StringBuilder b = new StringBuilder();
            for (String bm : p.bookmarks) {
                b.append("\\label{").append(label(bm)).append('}');
            }
            return b.toString();
        }

        static Equation displayEquation(Paragraph p) {
            if (p.text.runCount() == 1 && p.text.runObject(0) instanceof Equation) {
                Equation e = (Equation) p.text.runObject(0);
                return e.display ? e : null;
            }
            return null;
        }

        void paragraph(Paragraph p, Block next, int index) {
            if (MarkupProfile.isRaw(p)) {
                o.append(p.text.plainText()).append("\n\n");
                return;
            }
            String style = p.style == null ? "" : p.style;
            if (style.startsWith("Heading") && style.length() == 8) {
                int level = style.charAt(7) - '0';
                String[] lv = book ? BOOK_LEVELS : ARTICLE_LEVELS;
                String cmd = lv[Math.max(0, Math.min(lv.length - 1, level - 1))];
                String kept = p.texCommand;
                int bar = kept == null ? -1 : kept.indexOf('|');
                if (bar > 0 && kept.substring(bar + 1).equals(String.valueOf(level))) {
                    // read as a part or a starred heading, and still at the level it was read at
                    cmd = kept.substring(0, bar);
                }
                if (next instanceof Paragraph && "Bibliography".equals(((Paragraph) next).style)) {
                    return;
                }
                o.append('\\').append(cmd).append('{').append(runs(p.text, false)).append('}')
                        .append(labels(p)).append("\n\n");
                return;
            }
            if ("Title".equals(style)) {
                o.append("\\title{").append(runs(p.text, false)).append("}\n");
                return;
            }
            if ("Code".equals(style)) {
                o.append("\\begin{verbatim}\n").append(p.text.plainText()).append("\n\\end{verbatim}\n\n");
                return;
            }
            if ("Caption".equals(style)) {
                o.append("\\begin{figure}[h]\n");
                caption(p);
                o.append("\\end{figure}\n\n");
                return;
            }
            if ("Bibliography".equals(style)) {
                boolean first = index == 0 || !(blocks.get(index - 1) instanceof Paragraph)
                        || !"Bibliography".equals(((Paragraph) blocks.get(index - 1)).style);
                if (first) {
                    o.append(p.texCommand != null ? p.texCommand
                            : "\\bibliographystyle{plain}\n\\bibliography{references}").append("\n\n");
                }
                return;
            }
            Equation eq = displayEquation(p);
            if (eq != null) {
                if (eq.texSource != null) {
                    o.append(eq.texSource).append("\n\n");
                } else if (!p.bookmarks.isEmpty()) {
                    o.append("\\begin{equation}\n").append(labels(p)).append('\n')
                            .append(TexMath.write(eq.tree())).append("\n\\end{equation}\n\n");
                } else {
                    o.append("\\[\n").append(TexMath.write(eq.tree())).append("\n\\]\n\n");
                }
                return;
            }
            String text = runs(p.text, false);
            if (text.length() == 0 && p.bookmarks.isEmpty()) {
                return;
            }
            o.append(text).append(labels(p)).append("\n\n");
        }

        void table(Table t) {
            int cols = t.columns();
            int sample = t.rows() > t.headerRows ? t.headerRows : 0;
            o.append("\\begin{tabular}{");
            for (int c = 0; c < cols; c++) {
                o.append(alignChar(cellAlign(t, sample, c)));
            }
            o.append("}\n\\toprule\n");
            for (int r = 0; r < t.rows(); r++) {
                if (r == t.headerRows && r > 0) {
                    o.append("\\midrule\n");
                }
                int c = 0;
                boolean first = true;
                while (c < cols) {
                    if (!first) {
                        o.append(" & ");
                    }
                    first = false;
                    Table.Merge m = t.span(r, c);
                    String text = cellText(t, r, c);
                    if (m != null && m.row == r && m.column == c && m.columns > 1) {
                        o.append("\\multicolumn{").append(m.columns).append("}{")
                                .append(alignChar(cellAlign(t, r, c))).append("}{").append(text).append('}');
                        c += m.columns;
                    } else {
                        o.append(text);
                        c++;
                    }
                }
                o.append(" \\\\\n");
            }
            o.append("\\bottomrule\n\\end{tabular}\n");
        }

        static char alignChar(String a) {
            return Paragraph.CENTER.equals(a) ? 'c' : Paragraph.RIGHT.equals(a) ? 'r' : 'l';
        }

        static String cellAlign(Table t, int r, int c) {
            List<Block> cell = t.cell(r, c);
            if (cell != null && !cell.isEmpty() && cell.get(0) instanceof Paragraph) {
                return ((Paragraph) cell.get(0)).align;
            }
            return Paragraph.LEFT;
        }

        String cellText(Table t, int r, int c) {
            List<Block> cell = t.cell(r, c);
            StringBuilder b = new StringBuilder();
            if (cell != null) {
                for (Block x : cell) {
                    if (x instanceof Paragraph) {
                        if (b.length() > 0) {
                            b.append(" \\newline ");
                        }
                        b.append(runs(((Paragraph) x).text, false));
                    }
                }
            }
            return b.toString();
        }

        static boolean isRawStyle(TextStyle s) {
            return MONO.equals(s.font) && s.color == RAW_COLOR;
        }

        String runs(RichText t, boolean ignoreBold) {
            StringBuilder b = new StringBuilder();
            int count = t.runCount();
            for (int r = 0; r < count; r++) {
                TextStyle s = t.runStyle(r);
                Inline obj = t.runObject(r);
                String text = t.runText(r);
                if (skipParen && obj == null && text.startsWith(")")) {
                    text = text.substring(1);
                }
                skipParen = false;
                if (obj != null) {
                    if (obj instanceof Field && isEqRef((Field) obj, b, t, r)) {
                        b.setLength(b.length() - 1);
                        b.append("\\eqref{").append(label(refName((Field) obj))).append('}');
                        skipParen = true;
                        continue;
                    }
                    b.append(object(obj));
                    continue;
                }
                if (isRawStyle(s)) {
                    b.append(text);
                    continue;
                }
                b.append(wrap(escape(text), s, ignoreBold));
            }
            skipParen = false;
            return b.toString();
        }

        static boolean isEqRef(Field f, StringBuilder b, RichText t, int r) {
            if (!f.instruction.startsWith("REF ") || f.instruction.indexOf("\\r") < 0) {
                return false;
            }
            if (b.length() == 0 || b.charAt(b.length() - 1) != '(') {
                return false;
            }
            return r + 1 < t.runCount() && t.runObject(r + 1) == null && t.runText(r + 1).startsWith(")");
        }

        static String refName(Field f) {
            String rest = f.instruction.substring(f.instruction.indexOf(' ') + 1).trim();
            int sp = rest.indexOf(' ');
            return sp < 0 ? rest : rest.substring(0, sp);
        }

        static String wrap(String body, TextStyle s, boolean ignoreBold) {
            String r = body;
            if (MONO.equals(s.font)) {
                r = "\\texttt{" + r + "}";
            }
            if ((s.effects & TextStyle.SMALL_CAPS) != 0) {
                r = "\\textsc{" + r + "}";
            }
            if (TextStyle.SUPERSCRIPT.equals(s.script)) {
                r = "\\textsuperscript{" + r + "}";
            } else if (TextStyle.SUBSCRIPT.equals(s.script)) {
                r = "\\textsubscript{" + r + "}";
            }
            if (s.underline) {
                r = "\\underline{" + r + "}";
            }
            if (s.italic) {
                r = "\\emph{" + r + "}";
            }
            if (s.bold && !ignoreBold) {
                r = "\\textbf{" + r + "}";
            }
            if (s.link != null && s.link.length() > 0) {
                if (s.link.startsWith("#")) {
                    r = "\\hyperref[" + label(s.link.substring(1)) + "]{" + r + "}";
                } else if (s.link.equals(body)) {
                    r = "\\url{" + s.link + "}";
                } else {
                    r = "\\href{" + s.link + "}{" + r + "}";
                }
            }
            return r;
        }

        String object(Inline obj) {
            if (obj instanceof Equation) {
                Equation e = (Equation) obj;
                if (e.texSource != null) {
                    return e.texSource;
                }
                String m = TexMath.write(e.tree());
                return e.display ? "\\[" + m + "\\]" : "$" + m + "$";
            }
            if (obj instanceof Note) {
                Note n = (Note) obj;
                StringBuilder b = new StringBuilder("\\footnote{");
                boolean first = true;
                for (Block x : n.blocks) {
                    if (x instanceof Paragraph) {
                        if (!first) {
                            b.append(' ');
                        }
                        first = false;
                        b.append(runs(((Paragraph) x).text, false));
                    }
                }
                return b.append('}').toString();
            }
            if (obj instanceof Field) {
                Field f = (Field) obj;
                if (f.instruction.startsWith(CITATION)) {
                    return "\\cite{" + f.instruction.substring(CITATION.length()).trim() + "}";
                }
                if (f.instruction.startsWith("PAGEREF ")) {
                    return "\\pageref{" + label(refName(f)) + "}";
                }
                if (f.instruction.startsWith("REF ")) {
                    return "\\ref{" + label(refName(f)) + "}";
                }
                return escape(f.result == null ? "" : f.result);
            }
            if (obj instanceof Picture) {
                return graphic((Picture) obj);
            }
            return "";
        }

        static String escape(String s) {
            StringBuilder b = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '\\':
                        b.append("\\textbackslash{}");
                        break;
                    case '{':
                    case '}':
                    case '$':
                    case '&':
                    case '#':
                    case '_':
                    case '%':
                        b.append('\\').append(c);
                        break;
                    case '~':
                        b.append("\\textasciitilde{}");
                        break;
                    case '^':
                        b.append("\\textasciicircum{}");
                        break;
                    case '\n':
                        b.append("\\\\\n");
                        break;
                    case '-':
                        b.append(i + 1 < s.length() && s.charAt(i + 1) == '-' ? "-{}" : "-");
                        break;
                    case '`':
                        b.append("{`}");
                        break;
                    case '\'':
                        b.append(i + 1 < s.length() && s.charAt(i + 1) == '\'' ? "'{}" : "'");
                        break;
                    case 0xa0:
                        b.append('~');
                        break;
                    case 0x2009:
                        b.append("\\,");
                        break;
                    case 0x2013:
                        b.append("--");
                        break;
                    case 0x2014:
                        b.append("---");
                        break;
                    case 0x201c:
                        b.append("``");
                        break;
                    case 0x201d:
                        b.append("''");
                        break;
                    case 0x2018:
                        b.append('`');
                        break;
                    case 0x2019:
                        b.append('\'');
                        break;
                    default:
                        if (c > 127) {
                            special(b, c);
                        } else {
                            b.append(c);
                        }
                        break;
                }
            }
            return b.toString();
        }

        static void special(StringBuilder b, char c) {
            for (int a = 0; a < ACCENT_CODES.length; a++) {
                for (int k = 0; k < ACCENT_CODES[a].length; k++) {
                    if (ACCENT_CODES[a][k] == c) {
                        b.append('\\').append(ACCENTS[a]).append('{').append(ACCENT_BASES[a].charAt(k)).append('}');
                        return;
                    }
                }
            }
            for (int k = 0; k < SYMBOL_CODES.length; k++) {
                if (SYMBOL_CODES[k] == c && c != 0x2013 && c != 0x2014) {
                    b.append('\\').append(SYMBOL_NAMES[k]).append("{}");
                    return;
                }
            }
            b.append(c);
        }
    }
}
