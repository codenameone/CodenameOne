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

import com.codename1.util.Base64;

import java.util.ArrayList;
import java.util.List;

/// AsciiDoc, read into blocks and written back.
///
/// Sections, paragraphs, admonition paragraphs, lists, `----` listings, `____` quotes, simple
/// `|===` tables, block images, links, cross references and the inline marks become model
/// structure. Everything else -- attribute entries, `include::`, conditionals, comments, block
/// attribute lines and titles, anchors, other delimited blocks, tables with cell specifiers -- is
/// kept verbatim as a raw paragraph (style `RawAsciiDoc`), so nothing the model cannot hold is
/// lost. A listing's `[source,java]` line is such a raw block, written directly above it.
///
/// Every block read remembers its exact source, the blank lines before it included
/// (`MarkupSource`); an unedited block is written back byte for byte, an edited one in the
/// canonical form below. Inline constructs the reader does not know (attribute references,
/// inline macros, passthroughs) stay in the text as typed and are written back as they are.
final class AsciiDocFormat {
    static final String RAW = "RawAsciiDoc";
    static final TextStyle RAW_STYLE = TextStyle.DEFAULT.withFont("Monospace").withColor(0x5f6b7a);
    static final int LINK_COLOR = 0x1a5fb4;
    static final int HIGHLIGHT = 0xfff176;
    private static final Document.Format FORMAT = Document.Format.ASCIIDOC;
    private static final String MONO = "Monospace";
    private static final String EMPTY_ATTR = "{empty}";
    static final String[] ADMONITIONS = {"NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION"};
    static final String[] ADMONITION_STYLES = {"Note", "Tip", "Important", "Warning", "Caution"};

    private AsciiDocFormat() {
    }

    // ---------------------------------------------------------------- reading

    static Document read(String src) {
        Reader r = new Reader(src);
        r.parse();
        Document d = new Document(r.out, null, null, r.ids.peek());
        d.language = Document.headerLanguage(src, ":lang:");
        return d;
    }

    /// One pass over the source. Every construct is emitted with the source it covers, from the
    /// end of the previous block, so the blocks' memos concatenate to the whole input.
    private static final class Reader {
        final String src;
        final String[] lines;
        final int[] starts;
        final int n;
        final Ids ids = new Ids();
        final List<Block> out = new ArrayList<Block>();
        int gapFrom;

        Reader(String src) {
            this.src = src;
            List<String> l = new ArrayList<String>();
            List<Integer> s = new ArrayList<Integer>();
            int at = 0;
            int len = src.length();
            while (at < len) {
                int nl = src.indexOf('\n', at);
                int end = nl < 0 ? len : nl;
                int e = end;
                if (e > at && src.charAt(e - 1) == '\r') {
                    e--;
                }
                s.add(Integer.valueOf(at));
                l.add(src.substring(at, e));
                at = nl < 0 ? len : nl + 1;
            }
            n = l.size();
            lines = l.toArray(new String[n]);
            starts = new int[n + 1];
            for (int i = 0; i < n; i++) {
                starts[i] = s.get(i).intValue();
            }
            starts[n] = len;
        }

        void parse() {
            int i = 0;
            while (i < n) {
                if (blank(lines[i])) {
                    i++;
                    continue;
                }
                i = construct(i);
            }
            if (!out.isEmpty() && gapFrom < src.length()) {
                Block last = out.get(out.size() - 1);
                String m = MarkupSource.of(last, FORMAT);
                MarkupSource.attach(last, FORMAT, (m == null ? "" : m) + src.substring(gapFrom));
            }
        }

        private void emit(Block b, int endLine) {
            int end = starts[endLine];
            MarkupSource.attach(b, FORMAT, src.substring(gapFrom, end));
            gapFrom = end;
            out.add(b);
        }

        private String text(int from, int to) {
            StringBuilder b = new StringBuilder();
            for (int i = from; i < to; i++) {
                if (i > from) {
                    b.append('\n');
                }
                b.append(lines[i]);
            }
            return b.toString();
        }

        private void raw(int from, int to) {
            emit(rawBlock(ids.next('p'), text(from, to)), to);
        }

        private int construct(int i) {
            String l = lines[i];
            int j = i;
            while (j < n && isPrefixLine(lines[j])) {
                j++;
            }
            if (j > i) {
                if (j < n && isDelimiter(lines[j])) {
                    return delimited(i, j);
                }
                raw(i, j);
                return j;
            }
            if (isDelimiter(l)) {
                return delimited(i, i);
            }
            int h = headingLevel(l);
            if (h > 0) {
                emit(heading(h, l.substring(h + 1).trim()), i + 1);
                return i + 1;
            }
            if (l.startsWith("image::")) {
                Picture p = image(l);
                if (p != null) {
                    emit(p, i + 1);
                } else {
                    raw(i, i + 1);
                }
                return i + 1;
            }
            if (isRawStart(l)) {
                int e = i + 1;
                boolean toBlank = isCallout(l) || isDescriptionTerm(l);
                while (e < n && !blank(lines[e]) && (toBlank || isRawStart(lines[e]))) {
                    e++;
                }
                raw(i, e);
                return e;
            }
            if ("+".equals(l.trim())) {
                raw(i, i + 1);
                return i + 1;
            }
            int[] item = listItem(l);
            if (item != null) {
                int e = i + 1;
                while (e < n && !breaksListItem(lines[e])) {
                    e++;
                }
                List<String> parts = new ArrayList<String>();
                parts.add(l.substring(item[2]));
                for (int k = i + 1; k < e; k++) {
                    parts.add(lines[k]);
                }
                String kind = item[0] == 1 ? Paragraph.NUMBERED : Paragraph.BULLET;
                emit(new Paragraph(ids.next('p'), "Normal", Paragraph.LEFT, kind, item[1], item[3],
                        0, 2, 0, 1.15f, false, false, inline(join(parts), TextStyle.DEFAULT)), e);
                return e;
            }
            if (l.charAt(0) == ' ' || l.charAt(0) == '\t') {
                int e = i + 1;
                while (e < n && !blank(lines[e])) {
                    e++;
                }
                raw(i, e);
                return e;
            }
            int e = i + 1;
            while (e < n && !breaksParagraph(lines[e])) {
                e++;
            }
            List<String> parts = new ArrayList<String>();
            for (int k = i; k < e; k++) {
                parts.add(lines[k]);
            }
            int adm = admonition(l);
            String style = "Normal";
            if (adm >= 0) {
                style = ADMONITION_STYLES[adm];
                parts.set(0, l.substring(ADMONITIONS[adm].length() + 1));
            }
            emit(new Paragraph(ids.next('p'), style, Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 8,
                    0, 1.15f, false, false, inline(join(parts), TextStyle.DEFAULT)), e);
            return e;
        }

        /// A delimited block opening at `d`, with block attribute lines from `from`.
        private int delimited(int from, int d) {
            String open = rtrim(lines[d]);
            boolean fence = open.startsWith("```");
            int c = d + 1;
            while (c < n && !(fence ? "```".equals(rtrim(lines[c])) : open.equals(rtrim(lines[c])))) {
                c++;
            }
            if (c >= n) {
                raw(from, n);
                return n;
            }
            if (!fence && open.charAt(0) == '-' && open.length() >= 4) {
                if (d > from) {
                    raw(from, d);
                }
                emit(code(ids.next('p'), text(d + 1, c)), c + 1);
                return c + 1;
            }
            if (open.charAt(0) == '_' && open.length() >= 4 && d == from && c > d + 1) {
                boolean simple = true;
                List<String> parts = new ArrayList<String>();
                for (int k = d + 1; k < c && simple; k++) {
                    String l = lines[k];
                    simple = !blank(l) && (k == d + 1 ? !startsConstruct(l) : !breaksListItem(l));
                    parts.add(l);
                }
                if (simple) {
                    emit(new Paragraph(ids.next('p'), "Quote", Paragraph.LEFT, Paragraph.NO_LIST,
                            0, 0, 0, 8, 0, 1.15f, false, false,
                            inline(join(parts), TextStyle.DEFAULT)), c + 1);
                    return c + 1;
                }
            }
            if ("|===".equals(open)) {
                Table t = table(from, d, c);
                if (t != null) {
                    if (d > from) {
                        raw(from, d);
                    }
                    emit(t, c + 1);
                    return c + 1;
                }
            }
            raw(from, c + 1);
            return c + 1;
        }

        private Paragraph heading(int level, String text) {
            String style = level == 1 ? "Title" : "Heading" + (level - 1);
            int h = level == 1 ? 1 : level - 1;
            TextStyle base = headingBase(h);
            return new Paragraph(ids.next('p'), style, Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 12,
                    6, 0, 1.15f, false, true, inline(text, base));
        }

        private Picture image(String l) {
            String r = rtrim(l);
            int open = r.indexOf('[');
            if (open < 0 || !r.endsWith("]")) {
                return null;
            }
            String target = r.substring(7, open);
            String attrs = r.substring(open + 1, r.length() - 1);
            if (target.length() == 0 || target.indexOf(' ') >= 0) {
                return null;
            }
            String alt;
            String rest;
            if (attrs.startsWith("\"")) {
                int q = 1;
                StringBuilder a = new StringBuilder();
                while (q < attrs.length() && attrs.charAt(q) != '"') {
                    if (attrs.charAt(q) == '\\' && q + 1 < attrs.length()
                            && attrs.charAt(q + 1) == '"') {
                        q++;
                    }
                    a.append(attrs.charAt(q));
                    q++;
                }
                if (q >= attrs.length()) {
                    return null;
                }
                alt = a.toString();
                rest = attrs.substring(q + 1);
                if (rest.length() > 0 && rest.charAt(0) != ',') {
                    return null;
                }
                rest = rest.length() > 0 ? rest.substring(1) : null;
            } else {
                if (attrs.indexOf('"') >= 0) {
                    return null;
                }
                int comma = attrs.indexOf(',');
                alt = comma < 0 ? attrs : attrs.substring(0, comma);
                rest = comma < 0 ? null : attrs.substring(comma + 1);
                if (alt.indexOf('=') >= 0) {
                    return null;
                }
            }
            float w = 144;
            float h = 144;
            if (rest != null) {
                String[] parts = split(rest, ',');
                if (parts.length != 2) {
                    return null;
                }
                w = number(parts[0]);
                h = number(parts[1]);
                if (w <= 0 || h <= 0) {
                    return null;
                }
            }
            Picture p = MarkdownFormat.image(target, alt, ids);
            if (p == null) {
                return null;
            }
            return p.withSize(w, h);
        }

        private Table table(int from, int d, int c) {
            int cols = -1;
            boolean header = false;
            boolean noHeader = false;
            for (int k = from; k < d; k++) {
                String a = lines[k];
                int ci = a.indexOf("cols=");
                if (ci >= 0) {
                    cols = columnCount(a, ci + 5);
                    if (cols <= 0) {
                        return null;
                    }
                }
                if (a.indexOf("noheader") >= 0) {
                    noHeader = true;
                } else if (a.indexOf("header") >= 0) {
                    header = true;
                }
            }
            List<List<String>> cells = new ArrayList<List<String>>();
            int firstLineCells = -1;
            boolean blankAfterFirst = false;
            boolean sawBlank = false;
            int firstLine = -1;
            for (int k = d + 1; k < c; k++) {
                String l = lines[k];
                if (blank(l)) {
                    sawBlank = true;
                    if (firstLine >= 0 && k == firstLine + 1) {
                        blankAfterFirst = true;
                    }
                    continue;
                }
                if (firstLine < 0) {
                    firstLine = k;
                }
                List<String> segs = new ArrayList<String>();
                String lead = splitCells(l, segs);
                if (lead == null) {
                    return null;
                }
                if (lead.trim().length() > 0) {
                    if (cells.isEmpty() || sawBlank) {
                        return null;
                    }
                    cells.get(cells.size() - 1).add(lead);
                }
                for (String s : segs) {
                    List<String> cell = new ArrayList<String>();
                    cell.add(s);
                    cells.add(cell);
                }
                if (!segs.isEmpty()) {
                    sawBlank = false;
                }
                if (k == firstLine) {
                    firstLineCells = segs.size();
                }
            }
            if (cols < 0) {
                cols = firstLineCells;
            }
            if (cols <= 0 || cells.isEmpty() || cells.size() % cols != 0) {
                return null;
            }
            if (!header && !noHeader && firstLineCells == cols && blankAfterFirst
                    && firstLine == d + 1) {
                header = true;
            }
            List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
            for (int r = 0; r < cells.size() / cols; r++) {
                List<List<Block>> row = new ArrayList<List<Block>>();
                for (int k = 0; k < cols; k++) {
                    List<String> parts = cells.get(r * cols + k);
                    List<Block> cell = new ArrayList<Block>();
                    cell.add(new Paragraph(ids.next('p'), inline(join(parts).replace("\\|", "|"),
                            TextStyle.DEFAULT)));
                    row.add(cell);
                }
                rows.add(row);
            }
            return new Table(ids.next('t'), rows, null, header ? 1 : 0);
        }
    }

    static Paragraph rawBlock(String id, String text) {
        return new Paragraph(id, RAW, Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 0, 0, 1, false,
                false, RichText.of(text, RAW_STYLE));
    }

    static Paragraph code(String id, String text) {
        return new Paragraph(id, "Code", Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 0, 0, 1, false,
                false, RichText.of(text, TextStyle.DEFAULT.withFont(MONO)));
    }

    static TextStyle headingBase(int level) {
        return TextStyle.DEFAULT.withBold(true).withSize(HtmlFormat.headingSize(level));
    }

    /// The column count a `cols=` value names, or -1.
    private static int columnCount(String a, int at) {
        String v;
        if (at < a.length() && a.charAt(at) == '"') {
            int q = a.indexOf('"', at + 1);
            if (q < 0) {
                return -1;
            }
            v = a.substring(at + 1, q);
        } else {
            int e = at;
            while (e < a.length() && a.charAt(e) != ',' && a.charAt(e) != ']') {
                e++;
            }
            v = a.substring(at, e);
        }
        String[] parts = split(v, v.indexOf(';') >= 0 ? ';' : ',');
        if (parts.length == 1 && digits(parts[0].trim())) {
            return Integer.parseInt(parts[0].trim());
        }
        int count = 0;
        for (String p : parts) {
            String t = p.trim();
            int star = t.indexOf('*');
            if (star > 0 && digits(t.substring(0, star))) {
                count += Integer.parseInt(t.substring(0, star));
            } else {
                count++;
            }
        }
        return count;
    }

    /// Splits a table line at unescaped pipes into the segments after each pipe; returns the
    /// text before the first pipe, or null when a cell carries a specifier (`a|`, `2+|`).
    private static String splitCells(String l, List<String> segs) {
        int last = -1;
        String lead = null;
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (c == '\\' && i + 1 < l.length() && l.charAt(i + 1) == '|') {
                i++;
                continue;
            }
            if (c != '|') {
                continue;
            }
            int ws = i;
            while (ws > 0 && !isSpace(l.charAt(ws - 1)) && l.charAt(ws - 1) != '|') {
                ws--;
            }
            if (ws < i && isCellSpec(l.substring(ws, i))) {
                return null;
            }
            if (last < 0) {
                lead = l.substring(0, i);
            } else {
                segs.add(l.substring(last + 1, i));
            }
            last = i;
        }
        if (last < 0) {
            return l;
        }
        segs.add(l.substring(last + 1));
        return lead;
    }

    private static boolean isCellSpec(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= '0' && c <= '9' || c == '.' || c == '+' || c == '*' || c == '<' || c == '>'
                    || c == '^' || c >= 'a' && c <= 'z')) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- line classes

    static boolean blank(String l) {
        for (int i = 0; i < l.length(); i++) {
            if (!isSpace(l.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static String rtrim(String l) {
        int e = l.length();
        while (e > 0 && isSpace(l.charAt(e - 1))) {
            e--;
        }
        return l.substring(0, e);
    }

    static boolean isPrefixLine(String l) {
        String r = rtrim(l);
        if (r.length() >= 2 && r.charAt(0) == '[' && r.charAt(r.length() - 1) == ']') {
            return true;
        }
        return r.length() > 1 && r.charAt(0) == '.' && r.charAt(1) != '.' && !isSpace(r.charAt(1));
    }

    static boolean isDelimiter(String l) {
        String r = rtrim(l);
        if (r.startsWith("```")) {
            return true;
        }
        if ("--".equals(r)) {
            return true;
        }
        if (r.length() == 4 && r.charAt(1) == '=' && r.charAt(2) == '=' && r.charAt(3) == '='
                && "|,:!".indexOf(r.charAt(0)) >= 0) {
            return true;
        }
        if (r.length() < 4) {
            return false;
        }
        char c = r.charAt(0);
        if ("-.=*_+/".indexOf(c) < 0) {
            return false;
        }
        for (int i = 1; i < r.length(); i++) {
            if (r.charAt(i) != c) {
                return false;
            }
        }
        return true;
    }

    static int headingLevel(String l) {
        int k = 0;
        while (k < l.length() && l.charAt(k) == '=') {
            k++;
        }
        if (k == 0 || k > 6 || k + 1 >= l.length() || l.charAt(k) != ' ') {
            return 0;
        }
        return blank(l.substring(k)) ? 0 : k;
    }

    static boolean isRawStart(String l) {
        if (l.startsWith("//")) {
            return true;
        }
        if (l.startsWith("'''") || l.startsWith("<<<") || isCallout(l) || isDescriptionTerm(l)) {
            return true;
        }
        if (l.length() > 2 && l.charAt(0) == ':') {
            int e = l.indexOf(':', 1);
            if (e > 1 && (e + 1 == l.length() || l.charAt(e + 1) == ' ')) {
                return true;
            }
        }
        int m = l.indexOf("::");
        if (m > 0 && l.endsWith("]")) {
            for (int i = 0; i < m; i++) {
                char c = l.charAt(i);
                if (!(c >= 'a' && c <= 'z' || c == '-')) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean isCallout(String l) {
        if (l.length() < 4 || l.charAt(0) != '<') {
            return false;
        }
        int e = l.indexOf('>');
        return e > 1 && (digits(l.substring(1, e)) || ".".equals(l.substring(1, e)))
                && e + 1 < l.length() && l.charAt(e + 1) == ' ';
    }

    private static boolean isDescriptionTerm(String l) {
        if (isSpace(l.charAt(0))) {
            return false;
        }
        String r = rtrim(l);
        for (int i = 1; i + 1 < r.length(); i++) {
            char c = r.charAt(i);
            if ((c == ':' || c == ';') && r.charAt(i + 1) == c
                    && (i + 2 == r.length() || r.charAt(i + 2) == ' ')) {
                char p = r.charAt(i - 1);
                return p != c && !isSpace(p);
            }
        }
        return false;
    }

    /// {kind (0 bullet, 1 number), level, text start, number} or null.
    static int[] listItem(String l) {
        int i = 0;
        while (i < l.length() && isSpace(l.charAt(i))) {
            i++;
        }
        if (i >= l.length()) {
            return null;
        }
        char c = l.charAt(i);
        int kind;
        int level;
        int number = 0;
        int m = i;
        if (c == '*' || c == '.') {
            while (m < l.length() && l.charAt(m) == c) {
                m++;
            }
            if (m - i > 5) {
                return null;
            }
            kind = c == '*' ? 0 : 1;
            level = m - i - 1;
        } else if (c == '-') {
            m = i + 1;
            kind = 0;
            level = 0;
        } else if (c >= '0' && c <= '9') {
            while (m < l.length() && l.charAt(m) >= '0' && l.charAt(m) <= '9' && m - i < 9) {
                m++;
            }
            if (m >= l.length() || l.charAt(m) != '.') {
                return null;
            }
            number = Integer.parseInt(l.substring(i, m));
            m++;
            kind = 1;
            level = 0;
        } else {
            return null;
        }
        if (m >= l.length() || !isSpace(l.charAt(m))) {
            return null;
        }
        int t = m;
        while (t < l.length() && isSpace(l.charAt(t))) {
            t++;
        }
        if (t >= l.length()) {
            return null;
        }
        return new int[] {kind, level, t, number};
    }

    static int admonition(String l) {
        for (int i = 0; i < ADMONITIONS.length; i++) {
            String a = ADMONITIONS[i];
            if (l.startsWith(a) && l.length() > a.length() + 1 && l.charAt(a.length()) == ':'
                    && l.charAt(a.length() + 1) == ' ') {
                return i;
            }
        }
        return -1;
    }

    /// Whether a line read on its own would start something other than a plain paragraph.
    static boolean startsConstruct(String l) {
        if (l.length() == 0 || isSpace(l.charAt(0))) {
            return true;
        }
        return isPrefixLine(l) || isDelimiter(l) || headingLevel(l) > 0 || l.startsWith("image::")
                || isRawStart(l) || "+".equals(l.trim()) || listItem(l) != null || admonition(l) >= 0;
    }

    static boolean breaksParagraph(String l) {
        return blank(l) || "+".equals(l.trim()) || isDelimiter(l) || listItem(l) != null
                || l.startsWith("//");
    }

    static boolean breaksListItem(String l) {
        return breaksParagraph(l) || isPrefixLine(l) || isRawStart(l);
    }

    private static boolean special(String l) {
        return startsConstruct(l) || breaksListItem(l);
    }

    /// Joins source lines into paragraph text: soft breaks become spaces, a trailing ` +` a
    /// line break, and a leading `{empty}` that protects a line is dropped.
    static String join(List<String> parts) {
        StringBuilder b = new StringBuilder();
        boolean hard = false;
        for (int k = 0; k < parts.size(); k++) {
            String p = parts.get(k).trim();
            if (p.startsWith(EMPTY_ATTR) && special(p.substring(EMPTY_ATTR.length()))) {
                p = p.substring(EMPTY_ATTR.length());
            }
            boolean nextHard = false;
            if (p.endsWith(" +")) {
                p = rtrim(p.substring(0, p.length() - 1));
                nextHard = true;
            }
            if (k > 0 && (hard || b.length() > 0 && p.length() > 0)) {
                b.append(hard ? '\n' : ' ');
            }
            b.append(p);
            hard = nextHard;
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- inline reading

    static RichText inline(String s, TextStyle base) {
        RichText.Builder b = new RichText.Builder();
        inline(s, 0, s.length(), base, b);
        return b.build();
    }

    private static void inline(String s, int from, int to, TextStyle style, RichText.Builder b) {
        StringBuilder plain = new StringBuilder();
        int i = from;
        while (i < to) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < to) {
                char d = s.charAt(i + 1);
                if ("*_`#^~".indexOf(d) >= 0 || d == '<' && i + 2 < to && s.charAt(i + 2) == '<') {
                    plain.append(d);
                    i += 2;
                    continue;
                }
                int scheme = urlAt(s, i + 1, to);
                if (scheme > 0) {
                    plain.append(s.substring(i + 1, i + 1 + scheme));
                    i += 1 + scheme;
                    continue;
                }
            }
            if (c == '+') {
                int k = 1;
                while (k < 3 && i + k < to && s.charAt(i + k) == '+') {
                    k++;
                }
                String mark = s.substring(i, i + k);
                int end = s.indexOf(mark, i + k);
                if (end > i + k && end + k <= to && (k > 1 || constrainedOpen(s, i, to, '+')
                        && constrainedClose(s, end, to, '+'))) {
                    plain.append(s.substring(i, end + k));
                    i = end + k;
                    continue;
                }
            }
            if (c == '`') {
                if (i + 1 < to && s.charAt(i + 1) == '`') {
                    int end = s.indexOf("``", i + 2);
                    if (end > i + 2 && end + 2 <= to) {
                        flush(plain, style, b);
                        b.append(s.substring(i + 2, end), style.withFont(MONO));
                        i = end + 2;
                        continue;
                    }
                }
                int end = s.indexOf('`', i + 1);
                if (end > i + 1 && end < to) {
                    flush(plain, style, b);
                    b.append(s.substring(i + 1, end), style.withFont(MONO));
                    i = end + 1;
                    continue;
                }
            }
            if (c == '[' && i + 2 < to) {
                TextStyle role = null;
                int len = 0;
                if (s.startsWith("[.underline]#", i)) {
                    role = style.withUnderline(true);
                    len = 12;
                } else if (s.startsWith("[.line-through]#", i)) {
                    role = style.withStrike(true);
                    len = 15;
                }
                if (role != null) {
                    int[] span = span(s, i + len, to, '#');
                    if (span != null) {
                        flush(plain, style, b);
                        inline(s, span[0], span[1], role, b);
                        i = span[1] + span[2];
                        continue;
                    }
                }
            }
            if (c == '*' || c == '_' || c == '#') {
                int[] span = span(s, i, to, c);
                if (span != null) {
                    flush(plain, style, b);
                    TextStyle st = c == '*' ? style.withBold(true) : c == '_' ? style.withItalic(true)
                            : style.withBackground(HIGHLIGHT);
                    inline(s, span[0], span[1], st, b);
                    i = span[1] + span[2];
                    continue;
                }
            }
            if (c == '^' || c == '~') {
                int end = s.indexOf(c, i + 1);
                if (end > i + 1 && end < to && noSpace(s, i + 1, end)) {
                    flush(plain, style, b);
                    inline(s, i + 1, end, style.withScript(c == '^' ? TextStyle.SUPERSCRIPT
                            : TextStyle.SUBSCRIPT), b);
                    i = end + 1;
                    continue;
                }
            }
            if (c == '<' && i + 3 < to && s.charAt(i + 1) == '<') {
                int end = s.indexOf(">>", i + 2);
                if (end > i + 2 && end + 2 <= to) {
                    String inner = s.substring(i + 2, end);
                    int comma = inner.indexOf(',');
                    String id = comma < 0 ? inner : inner.substring(0, comma);
                    if (id.length() > 0 && noSpace(id, 0, id.length()) && id.indexOf('<') < 0) {
                        flush(plain, style, b);
                        TextStyle ls = linkStyle(style, "#" + id);
                        if (comma < 0) {
                            b.append(id, ls);
                        } else {
                            int ls0 = i + 2 + comma + 1;
                            while (ls0 < end && s.charAt(ls0) == ' ') {
                                ls0++;
                            }
                            if (ls0 >= end) {
                                b.append(id, ls);
                            } else {
                                inline(s, ls0, end, ls, b);
                            }
                        }
                        i = end + 2;
                        continue;
                    }
                }
            }
            int u = (i == from || !isWord(s.charAt(i - 1)) && s.charAt(i - 1) != '\\')
                    ? urlAt(s, i, to) : 0;
            if (u > 0) {
                boolean macro = s.startsWith("link:", i);
                int start = macro ? i + 5 : i;
                int e = start;
                while (e < to && !isSpace(s.charAt(e)) && s.charAt(e) != '[' && s.charAt(e) != '<'
                        && s.charAt(e) != '"') {
                    e++;
                }
                if (e < to && s.charAt(e) == '[') {
                    int close = closeBracket(s, e + 1, to);
                    if (close > 0 && e > start) {
                        String url = s.substring(start, e);
                        flush(plain, style, b);
                        TextStyle ls = linkStyle(style, url);
                        if (close == e + 1) {
                            b.append(url, ls);
                        } else {
                            String label = s.substring(e + 1, close).replace("\\]", "]");
                            inline(label, 0, label.length(), ls, b);
                        }
                        i = close + 1;
                        continue;
                    }
                } else if (!macro) {
                    while (e > start && ".,;:!?)'".indexOf(s.charAt(e - 1)) >= 0) {
                        e--;
                    }
                    if (e > start + u) {
                        String url = s.substring(start, e);
                        flush(plain, style, b);
                        b.append(url, linkStyle(style, url));
                        i = e;
                        continue;
                    }
                }
            }
            plain.append(c);
            i++;
        }
        flush(plain, style, b);
    }

    static TextStyle linkStyle(TextStyle style, String url) {
        return style.withLink(url).withUnderline(true).withColor(LINK_COLOR);
    }

    private static void flush(StringBuilder plain, TextStyle style, RichText.Builder b) {
        if (plain.length() > 0) {
            b.append(plain.toString(), style);
            plain.setLength(0);
        }
    }

    /// The length of the URL scheme starting at `i`, or 0.
    private static int urlAt(String s, int i, int to) {
        String[] schemes = {"https://", "http://", "mailto:", "link:"};
        for (String sc : schemes) {
            if (i + sc.length() <= to && s.startsWith(sc, i)) {
                return sc.length();
            }
        }
        return 0;
    }

    private static int closeBracket(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < to && s.charAt(i + 1) == ']') {
                i++;
            } else if (c == ']') {
                return i;
            }
        }
        return -1;
    }

    /// {inner start, inner end, marker length} of a `*`, `_` or `#` span at `i`, or null.
    private static int[] span(String s, int i, int to, char c) {
        if (i + 1 < to && s.charAt(i + 1) == c) {
            int end = s.indexOf(String.valueOf(c) + c, i + 2);
            if (end > i + 2 && end + 2 <= to) {
                return new int[] {i + 2, end, 2};
            }
            return null;
        }
        if (!constrainedOpen(s, i, to, c)) {
            return null;
        }
        for (int j = i + 2; j < to; j++) {
            if (s.charAt(j) == c && constrainedClose(s, j, to, c)) {
                return new int[] {i + 1, j, 1};
            }
        }
        return null;
    }

    private static boolean constrainedOpen(String s, int i, int to, char c) {
        if (i > 0) {
            char p = s.charAt(i - 1);
            if (isWord(p) || p == c) {
                return false;
            }
        }
        return i + 1 < to && !isSpace(s.charAt(i + 1)) && s.charAt(i + 1) != c;
    }

    private static boolean constrainedClose(String s, int j, int to, char c) {
        if (isSpace(s.charAt(j - 1))) {
            return false;
        }
        return j + 1 >= to || !isWord(s.charAt(j + 1)) && s.charAt(j + 1) != c;
    }

    private static boolean noSpace(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (isSpace(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    static boolean isWord(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c > 127;
    }

    private static boolean digits(String s) {
        if (s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private static float number(String s) {
        String t = s.trim();
        if (t.startsWith("width=") || t.startsWith("height=")) {
            t = t.substring(t.indexOf('=') + 1);
        }
        if (t.length() == 0 || t.length() > 12) {
            return -1;
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(c >= '0' && c <= '9' || c == '.')) {
                return -1;
            }
        }
        try {
            return Float.parseFloat(t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String[] split(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (true) {
            int k = s.indexOf(sep, at);
            if (k < 0) {
                out.add(s.substring(at));
                break;
            }
            out.add(s.substring(at, k));
            at = k + 1;
        }
        return out.toArray(new String[out.size()]);
    }

    // ---------------------------------------------------------------- writing

    static String write(Document d) {
        StringBuilder o = new StringBuilder();
        Block prev = null;
        for (Block b : d.blocks) {
            String memo = MarkupSource.of(b, FORMAT);
            if (memo != null) {
                o.append(memo);
                prev = b;
                continue;
            }
            String t = block(b);
            if (t == null) {
                continue;
            }
            if (o.length() > 0) {
                if (o.charAt(o.length() - 1) != '\n') {
                    o.append('\n');
                }
                if (needsGap(prev, b)) {
                    o.append('\n');
                }
            }
            o.append(t);
            prev = b;
        }
        return o.toString();
    }

    private static boolean isRaw(Block b) {
        return b instanceof Paragraph && RAW.equals(((Paragraph) b).style);
    }

    private static boolean needsGap(Block prev, Block b) {
        if (prev == null) {
            return false;
        }
        if (isRaw(b) && "+".equals(((Paragraph) b).text.plainText().trim())) {
            return false;
        }
        if (isRaw(prev)) {
            String t = ((Paragraph) prev).text.plainText();
            String last = t.substring(t.lastIndexOf('\n') + 1);
            if (isPrefixLine(last) || "+".equals(last.trim())) {
                return false;
            }
        }
        return !(isList(prev) && isList(b));
    }

    private static boolean isList(Block b) {
        return b instanceof Paragraph && !Paragraph.NO_LIST.equals(((Paragraph) b).list);
    }

    /// The canonical form of one block, ending in a newline; null for blocks AsciiDoc drops.
    static String block(Block block) {
        StringBuilder o = new StringBuilder();
        if (block instanceof Paragraph) {
            paragraph(o, (Paragraph) block);
        } else if (block instanceof Table) {
            table(o, (Table) block);
        } else if (block instanceof Picture) {
            Picture p = (Picture) block;
            o.append("image::").append(target(p)).append('[').append(imageAttrs(p)).append("]\n");
        } else {
            return null;
        }
        return o.toString();
    }

    private static void paragraph(StringBuilder o, Paragraph p) {
        if (RAW.equals(p.style)) {
            o.append(p.text.plainText()).append('\n');
            return;
        }
        if ("Code".equals(p.style)) {
            String t = p.text.plainText();
            String framed = "\n" + t + "\n";
            StringBuilder delim = new StringBuilder("----");
            while (framed.indexOf("\n" + delim + "\n") >= 0) {
                delim.append('-');
            }
            o.append(delim).append('\n');
            if (t.length() > 0) {
                o.append(t).append('\n');
            }
            o.append(delim).append('\n');
            return;
        }
        int h = p.headingLevel();
        if (h > 0) {
            int marks = "Title".equals(p.style) ? 1 : Math.min(6, h + 1);
            for (int i = 0; i < marks; i++) {
                o.append('=');
            }
            o.append(' ').append(runs(p.text, headingBase(h)).replace(" +\n", " ")).append('\n');
            return;
        }
        String body = runs(p.text, TextStyle.DEFAULT);
        if (!Paragraph.NO_LIST.equals(p.list)) {
            if (Paragraph.NUMBERED.equals(p.list) && p.listStart > 0 && p.listLevel == 0) {
                o.append(p.listStart).append(". ");
            } else {
                char m = Paragraph.NUMBERED.equals(p.list) ? '.' : '*';
                for (int i = 0; i <= p.listLevel && i < 5; i++) {
                    o.append(m);
                }
                o.append(' ');
            }
            o.append(protect(body, false)).append('\n');
            return;
        }
        if ("Quote".equals(p.style)) {
            o.append("____\n").append(protect(body, true)).append("\n____\n");
            return;
        }
        for (int i = 0; i < ADMONITION_STYLES.length; i++) {
            if (ADMONITION_STYLES[i].equals(p.style)) {
                o.append(ADMONITIONS[i]).append(": ").append(protect(body, false)).append('\n');
                return;
            }
        }
        o.append(protect(body, true)).append('\n');
    }

    /// Prefixes `{empty}` to every line that would otherwise read as other syntax.
    private static String protect(String body, boolean first) {
        String[] ls = split(body, '\n');
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ls.length; i++) {
            if (i > 0) {
                b.append('\n');
            }
            String l = ls[i];
            if ((i > 0 || first) && special(l)) {
                b.append(EMPTY_ATTR);
            }
            b.append(l);
        }
        return b.toString();
    }

    private static void table(StringBuilder o, Table t) {
        o.append("|===\n");
        for (int r = 0; r < t.rows(); r++) {
            for (int c = 0; c < t.columns(); c++) {
                if (c > 0) {
                    o.append(' ');
                }
                o.append('|');
                String cell = t.covered(r, c) ? "" : cellText(t.cell(r, c));
                if (cell.length() > 0) {
                    o.append(' ').append(cell);
                }
            }
            o.append('\n');
            if (r == 0 && t.headerRows > 0 && t.rows() > 0) {
                o.append('\n');
            }
        }
        o.append("|===\n");
    }

    private static String cellText(List<Block> blocks) {
        StringBuilder b = new StringBuilder();
        for (Block x : blocks) {
            if (x instanceof Paragraph && !"Code".equals(((Paragraph) x).style)
                    && !RAW.equals(((Paragraph) x).style)) {
                String s = runs(((Paragraph) x).text, TextStyle.DEFAULT);
                if (s.length() == 0) {
                    continue;
                }
                if (b.length() > 0) {
                    b.append(" +\n");
                }
                b.append(s);
            }
        }
        return b.toString().replace("|", "\\|");
    }

    private static String target(Picture p) {
        if (p.isLinked()) {
            return p.source.replace(" ", "%20").replace("[", "%5B");
        }
        return "data:" + p.mimeType + ";base64," + Base64.encodeNoNewline(p.data());
    }

    private static String imageAttrs(Picture p) {
        String alt = p.description;
        StringBuilder b = new StringBuilder();
        if (alt.indexOf(',') >= 0 || alt.indexOf('"') >= 0 || alt.indexOf(']') >= 0
                || alt.indexOf('=') >= 0) {
            b.append('"').append(alt.replace("\"", "\\\"")).append('"');
        } else {
            b.append(alt);
        }
        if (p.width != 144 || p.height != 144) {
            b.append(',').append(num(p.width)).append(',').append(num(p.height));
        }
        return b.toString().replace('\n', ' ');
    }

    private static String num(float f) {
        int i = (int) f;
        return i == f ? String.valueOf(i) : String.valueOf(f);
    }

    // ---------------------------------------------------------------- inline writing

    /// One piece of text to write: a run's characters, or markup written as is.
    private static final class Piece {
        final String text;
        final TextStyle style;
        final boolean markup;

        Piece(String text, TextStyle style, boolean markup) {
            this.text = text;
            this.style = style;
            this.markup = markup;
        }
    }

    private static final int L_LINK = 0;
    private static final int L_BOLD = 1;
    private static final int L_ITALIC = 2;
    private static final int L_HIGHLIGHT = 3;
    private static final int L_UNDERLINE = 4;
    private static final int L_STRIKE = 5;
    private static final int L_SCRIPT = 6;
    private static final int L_CODE = 7;
    private static final int LEVELS = 8;

    static String runs(RichText text, TextStyle base) {
        List<Piece> ps = new ArrayList<Piece>();
        for (int i = 0; i < text.runCount(); i++) {
            TextStyle s = text.runStyle(i);
            Inline object = text.runObject(i);
            if (s.revision != null && s.revision.isDeletion()) {
                continue;
            }
            if (object instanceof Field) {
                ps.add(new Piece(((Field) object).result, s, false));
            } else if (object instanceof Note) {
                ps.add(new Piece("footnote:[" + ((Note) object).plainText().replace('\n', ' ')
                        .replace("]", "\\]") + "]", s, true));
            } else if (object instanceof Picture) {
                Picture p = (Picture) object;
                ps.add(new Piece("image:" + target(p) + "[" + imageAttrs(p) + "]", s, true));
            } else if (object instanceof TextBreak) {
                // no inline page break in AsciiDoc: a line break, as it was read before
                ps.add(new Piece("\n", s, false));
            } else if (object == null) {
                ps.add(new Piece(text.runText(i), s, false));
            }
        }
        StringBuilder o = new StringBuilder();
        emit(ps, 0, ps.size(), 0, base, o, ' ');
        return o.toString();
    }

    private static Object key(Piece p, int level, TextStyle base) {
        TextStyle s = p.style;
        switch (level) {
            case L_LINK:
                return s.link.length() > 0 ? s.link : null;
            case L_BOLD:
                return s.bold && !base.bold ? Boolean.TRUE : null;
            case L_ITALIC:
                return s.italic && !base.italic ? Boolean.TRUE : null;
            case L_HIGHLIGHT:
                return s.background != TextStyle.NO_BACKGROUND ? Boolean.TRUE : null;
            case L_UNDERLINE:
                return s.underline && s.link.length() == 0 ? Boolean.TRUE : null;
            case L_STRIKE:
                return s.strike ? Boolean.TRUE : null;
            case L_SCRIPT:
                return TextStyle.BASELINE.equals(s.script) ? null : s.script;
            default:
                return MONO.equals(s.font) && !MONO.equals(base.font) && !p.markup ? Boolean.TRUE
                        : null;
        }
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    private static char lastChar(StringBuilder o, char outer) {
        return o.length() == 0 ? outer : o.charAt(o.length() - 1);
    }

    private static char firstChar(List<Piece> ps, int at) {
        return at < ps.size() && ps.get(at).text.length() > 0 ? ps.get(at).text.charAt(0) : ' ';
    }

    private static String plainOf(List<Piece> ps, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) {
            b.append(ps.get(i).text);
        }
        return b.toString();
    }

    private static void emit(List<Piece> ps, int from, int to, int level, TextStyle base,
            StringBuilder o, char outer) {
        if (level == LEVELS) {
            for (int i = from; i < to; i++) {
                Piece p = ps.get(i);
                o.append(p.markup ? p.text : escape(p.text));
            }
            return;
        }
        int i = from;
        while (i < to) {
            Object k = key(ps.get(i), level, base);
            int j = i + 1;
            while (j < to && same(k, key(ps.get(j), level, base))) {
                j++;
            }
            if (k == null) {
                emit(ps, i, j, level + 1, base, o, outer);
            } else {
                wrap(ps, i, j, level, k, base, o, outer, firstChar(ps, j));
            }
            i = j;
        }
    }

    private static void wrap(List<Piece> ps, int i, int j, int level, Object k, TextStyle base,
            StringBuilder o, char outer, char next) {
        String inner = plainOf(ps, i, j);
        char prev = lastChar(o, outer);
        if (level == L_CODE) {
            if (inner.indexOf('`') < 0) {
                o.append('`').append(inner.replace("\n", " +\n")).append('`');
            } else if (inner.indexOf("``") < 0 && inner.charAt(inner.length() - 1) != '`'
                    && inner.charAt(0) != '`') {
                o.append("``").append(inner.replace("\n", " +\n")).append("``");
            } else {
                o.append(escape(inner));
            }
            return;
        }
        if (level == L_LINK) {
            String url = (String) k;
            StringBuilder label = new StringBuilder();
            emit(ps, i, j, level + 1, base, label, url.startsWith("#") ? ',' : '[');
            String l = label.toString();
            if (url.startsWith("#")) {
                String id = url.substring(1);
                if (l.equals(id)) {
                    o.append("<<").append(id).append(">>");
                } else {
                    o.append("<<").append(id).append(',').append(l).append(">>");
                }
                return;
            }
            boolean scheme = url.startsWith("http://") || url.startsWith("https://")
                    || url.startsWith("mailto:");
            if (scheme && l.equals(url) && !url.startsWith("mailto:")
                    && (isSpace(next) || j >= ps.size())) {
                o.append(url);
                return;
            }
            o.append(scheme ? "" : "link:").append(url.replace(" ", "%20").replace("[", "%5B"))
                    .append('[').append(l.equals(url) ? "" : l.replace("]", "\\]")).append(']');
            return;
        }
        if (level == L_SCRIPT) {
            char m = TextStyle.SUPERSCRIPT.equals(k) ? '^' : '~';
            o.append(m);
            emit(ps, i, j, level + 1, base, o, m);
            o.append(m);
            return;
        }
        String prefix = "";
        char m;
        if (level == L_BOLD) {
            m = '*';
        } else if (level == L_ITALIC) {
            m = '_';
        } else if (level == L_HIGHLIGHT) {
            m = '#';
        } else {
            m = '#';
            prefix = level == L_UNDERLINE ? "[.underline]" : "[.line-through]";
        }
        boolean constrained = inner.length() > 0 && !isSpace(inner.charAt(0))
                && !isSpace(inner.charAt(inner.length() - 1))
                && (prefix.length() > 0 || !isWord(prev) && prev != m)
                && !isWord(next) && next != m && "*_#`^~".indexOf(inner.charAt(0)) < 0
                && "*_#`^~".indexOf(inner.charAt(inner.length() - 1)) < 0;
        String mark = constrained ? String.valueOf(m) : String.valueOf(m) + m;
        o.append(prefix).append(mark);
        emit(ps, i, j, level + 1, base, o, m);
        o.append(mark);
    }

    /// Text written as it is when it reads back as itself; otherwise with every mark escaped.
    private static String escape(String t) {
        if (t.length() == 0) {
            return t;
        }
        RichText r = inline(t, TextStyle.DEFAULT);
        String out = t;
        if (!(r.runCount() == 1 && TextStyle.DEFAULT.equals(r.runStyle(0))
                && t.equals(r.plainText()))) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                if ("*_`#^~".indexOf(c) >= 0 || c == '<' && i + 1 < t.length()
                        && t.charAt(i + 1) == '<' || urlAt(t, i, t.length()) > 0) {
                    b.append('\\');
                }
                b.append(c);
            }
            out = b.toString();
        }
        return out.replace("\n", " +\n");
    }
}
