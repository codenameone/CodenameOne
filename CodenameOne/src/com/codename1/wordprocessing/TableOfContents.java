/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import java.util.List;

/// A table of contents: the Word `TOC` field, its switches and the entries it generates.
///
/// The table lives in a document as the paragraphs it shows, between the begin and the end
/// mark of a field whose instruction starts with `TOC`; a Word file writes it back as a
/// complex field around those paragraphs. [#update(Document, PageNumbers)] regenerates every
/// unlocked table from the document's headings, and
/// [#insert(Document, int, String, PageNumbers)] adds a new one.
///
/// The switches understood are:
///
/// - `\o "1-3"`: paragraphs with a heading style of those levels (`Heading1` to `Heading9`)
/// - `\\u`: paragraphs with an explicit outline level as well
/// - `\t "Style,1,Other,2"`: paragraphs of the named styles, at the given levels
/// - `\h`: entries link to their headings
/// - `\z`: page numbers hidden in web layout (kept, nothing to hide here)
/// - `\n "2-3"`: no page number for those levels; `\n` alone for every level
/// - `\p "-"`: this separator between an entry and its page number instead of a right
///   aligned tab with a dot leader
///
/// With neither `\o`, `\\u` nor `\t` the table lists heading levels 1 to 9, as Word does.
public final class TableOfContents {
    /// The instruction Word writes for its default table.
    public static final String DEFAULT_INSTRUCTION = "TOC \\o \"1-3\" \\h \\z \\u";

    /// The page a paragraph lands on, as a layout knows it.
    public interface PageNumbers {
        /// The page of a paragraph.
        ///
        /// #### Parameters
        ///
        /// - `paragraphId`: the paragraph
        ///
        /// #### Returns
        ///
        /// the page number starting at 1, or 0 or less when it is not known
        int pageOf(String paragraphId);
    }

    private final String instruction;
    private int fromLevel;
    private int toLevel;
    private boolean outlineLevels;
    private boolean hyperlinks;
    private boolean hideInWeb;
    private final List<String> styles = new ArrayList<String>();
    private final List<Integer> styleLevels = new ArrayList<Integer>();
    private int omitFrom;
    private int omitTo;
    private String separator;

    private TableOfContents(String instruction) {
        this.instruction = instruction;
    }

    /// Whether an instruction is a table of contents field.
    ///
    /// #### Parameters
    ///
    /// - `instruction`: a field instruction, or null
    ///
    /// #### Returns
    ///
    /// true for a `TOC` field
    public static boolean isToc(String instruction) {
        if (instruction == null) {
            return false;
        }
        String s = instruction.trim();
        return s.length() >= 3 && s.regionMatches(true, 0, "TOC", 0, 3)
                && (s.length() == 3 || s.charAt(3) <= ' ' || s.charAt(3) == '\\');
    }

    /// Reads a `TOC` instruction.
    ///
    /// #### Parameters
    ///
    /// - `instruction`: the field instruction
    ///
    /// #### Returns
    ///
    /// the table it describes; an instruction that is not a table of contents reads as the
    /// default table
    public static TableOfContents parse(String instruction) {
        String ins = instruction == null ? "" : instruction.trim();
        TableOfContents t = new TableOfContents(ins);
        List<String> tokens = tokens(ins);
        boolean selected = false;
        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            if (tok.length() != 2 || tok.charAt(0) != '\\') {
                continue;
            }
            char c = Character.toLowerCase(tok.charAt(1));
            String arg = i + 1 < tokens.size() && !isSwitch(tokens.get(i + 1)) ? tokens.get(i + 1)
                    : null;
            if (c == 'o') {
                int[] r = range(arg, 1, 9);
                t.fromLevel = r[0];
                t.toLevel = r[1];
                selected = true;
            } else if (c == 'u') {
                t.outlineLevels = true;
                selected = true;
            } else if (c == 't' && arg != null) {
                t.styleList(arg);
                selected = true;
            } else if (c == 'h') {
                t.hyperlinks = true;
            } else if (c == 'z') {
                t.hideInWeb = true;
            } else if (c == 'n') {
                int[] r = range(arg, 1, 9);
                t.omitFrom = r[0];
                t.omitTo = r[1];
            } else if (c == 'p' && arg != null) {
                t.separator = arg;
            }
        }
        if (!selected) {
            t.fromLevel = 1;
            t.toLevel = 9;
        }
        return t;
    }

    private static boolean isSwitch(String tok) {
        return tok.length() == 2 && tok.charAt(0) == '\\';
    }

    // the instruction's words: a quoted run is one word without its quotes
    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c <= ' ') {
                i++;
            } else if (c == '"') {
                int end = s.indexOf('"', i + 1);
                if (end < 0) {
                    end = n;
                }
                out.add(s.substring(i + 1, end));
                i = end + 1;
            } else {
                int start = i;
                i++;
                if (c == '\\' && i < n) {
                    i++;
                } else {
                    while (i < n && s.charAt(i) > ' ' && s.charAt(i) != '"'
                            && s.charAt(i) != '\\') {
                        i++;
                    }
                }
                out.add(s.substring(start, i));
            }
        }
        return out;
    }

    // "a-b", "a" or null (every level) to a clamped range
    private static int[] range(String arg, int min, int max) {
        if (arg == null || arg.length() == 0) {
            return new int[] {min, max};
        }
        int dash = arg.indexOf('-');
        int a = number(dash < 0 ? arg : arg.substring(0, dash), min);
        int b = dash < 0 ? a : number(arg.substring(dash + 1), max);
        a = Math.max(min, Math.min(max, a));
        b = Math.max(a, Math.min(max, b));
        return new int[] {a, b};
    }

    private static int number(String s, int def) {
        int v = 0;
        boolean any = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9' && v < 1000) {
                v = v * 10 + (c - '0');
                any = true;
            }
        }
        return any ? v : def;
    }

    // "Style,1,Other,2": Word separates with the list separator, a comma or a semicolon
    private void styleList(String arg) {
        List<String> parts = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= arg.length(); i++) {
            if (i == arg.length() || arg.charAt(i) == ',' || arg.charAt(i) == ';') {
                parts.add(arg.substring(start, i).trim());
                start = i + 1;
            }
        }
        for (int i = 0; i < parts.size(); i++) {
            String name = parts.get(i);
            if (name.length() == 0) {
                continue;
            }
            int level = 1;
            if (i + 1 < parts.size()) {
                level = Math.max(1, Math.min(9, number(parts.get(i + 1), 1)));
                i++;
            }
            styles.add(name);
            styleLevels.add(Integer.valueOf(level));
        }
    }

    /// The instruction this table was read from.
    ///
    /// #### Returns
    ///
    /// the instruction
    public String getInstruction() {
        return instruction;
    }

    /// The first heading level listed by `\o`, or 0 when no heading levels are.
    ///
    /// #### Returns
    ///
    /// the level
    public int getFromLevel() {
        return fromLevel;
    }

    /// The last heading level listed by `\o`, or 0 when no heading levels are.
    ///
    /// #### Returns
    ///
    /// the level
    public int getToLevel() {
        return toLevel;
    }

    /// Whether entries link to their headings (`\h`).
    ///
    /// #### Returns
    ///
    /// true for links
    public boolean isHyperlinks() {
        return hyperlinks;
    }

    /// Whether page numbers are hidden in web layout (`\z`).
    ///
    /// #### Returns
    ///
    /// true when hidden
    public boolean isHideInWeb() {
        return hideInWeb;
    }

    /// Whether explicit outline levels are listed (`\\u`).
    ///
    /// #### Returns
    ///
    /// true when listed
    public boolean isOutlineLevels() {
        return outlineLevels;
    }

    /// Whether a level's entries show no page number (`\n`).
    ///
    /// #### Parameters
    ///
    /// - `level`: the entry level, 1 to 9
    ///
    /// #### Returns
    ///
    /// true when the number is left out
    public boolean omitsPageNumber(int level) {
        return omitFrom > 0 && level >= omitFrom && level <= omitTo;
    }

    /// The separator between an entry and its page number (`\p`), or null for a right aligned
    /// tab with a dot leader.
    ///
    /// #### Returns
    ///
    /// the separator or null
    public String getSeparator() {
        return separator;
    }

    /// The level a paragraph is listed at.
    ///
    /// #### Parameters
    ///
    /// - `p`: the paragraph
    ///
    /// #### Returns
    ///
    /// 1 to 9, or 0 when the paragraph is not listed
    public int levelOf(Paragraph p) {
        if (p.style.startsWith("TOC")) {
            return 0;
        }
        for (int i = 0; i < styles.size(); i++) {
            if (styles.get(i).equals(p.style) || styles.get(i).equals(spaced(p.style))) {
                return styleLevels.get(i).intValue();
            }
        }
        int h = headingStyleLevel(p.style);
        if (h > 0 && h >= fromLevel && h <= toLevel) {
            return h;
        }
        if (outlineLevels && p.outlineLevel > 0 && p.outlineLevel <= 9) {
            return p.outlineLevel;
        }
        return 0;
    }

    // "Heading1" as Word names it in a \t switch: "Heading 1"
    private static String spaced(String style) {
        int i = style.length();
        while (i > 0 && style.charAt(i - 1) >= '0' && style.charAt(i - 1) <= '9') {
            i--;
        }
        return i > 0 && i < style.length() ? style.substring(0, i) + " " + style.substring(i) : style;
    }

    private static int headingStyleLevel(String style) {
        if (style.length() == 8 && style.startsWith("Heading")) {
            char c = style.charAt(7);
            if (c >= '1' && c <= '9') {
                return c - '0';
            }
        }
        return 0;
    }

    /// The number of styles the `\t` switch lists.
    ///
    /// #### Returns
    ///
    /// the count, 0 when the instruction has no style list
    public int getStyleCount() {
        return styles.size();
    }

    /// A style the `\t` switch lists, by the name the instruction spells.
    ///
    /// #### Parameters
    ///
    /// - `i`: the index, below [#getStyleCount()]
    ///
    /// #### Returns
    ///
    /// the style name
    public String getStyle(int i) {
        return styles.get(i);
    }

    /// The level the `\t` switch gives a listed style.
    ///
    /// #### Parameters
    ///
    /// - `i`: the index, below [#getStyleCount()]
    ///
    /// #### Returns
    ///
    /// the level, 1 to 9
    public int getStyleLevel(int i) {
        return styleLevels.get(i).intValue();
    }

    /// The entries this table lists for a document, in document order.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `pages`: the page of each heading, or null to number every entry 1
    ///
    /// #### Returns
    ///
    /// the entry paragraphs, styled `TOC1` to `TOC9`
    public List<Paragraph> entries(Document d, PageNumbers pages) {
        return entries(d, pages, new int[1]);
    }

    private List<Paragraph> entries(Document d, PageNumbers pages, int[] ids) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        int depth = 0;
        for (Block b : d.blocks) {
            if (!(b instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) b;
            int before = depth;
            depth = Math.max(0, depth + marks(p));
            if (before > 0 || depth > 0) {
                // inside a table of contents: its own entries are not headings
                continue;
            }
            int level = levelOf(p);
            String text = p.plainText().trim();
            if (level <= 0 || text.length() == 0) {
                continue;
            }
            out.add(entry(d, p, level, text, pages, ids));
        }
        return out;
    }

    private Paragraph entry(Document d, Paragraph p, int level, String text, PageNumbers pages,
            int[] ids) {
        TextStyle st = TextStyle.DEFAULT;
        if (hyperlinks) {
            st = st.withLink("#" + anchor(p));
        }
        RichText.Builder rb = new RichText.Builder().append(text, st);
        List<TabStop> tabs = new ArrayList<TabStop>();
        if (!omitsPageNumber(level)) {
            int page = pages == null ? 1 : pages.pageOf(p.id);
            String num = page > 0 ? Integer.toString(page) : "1";
            if (separator != null) {
                rb.append(separator, st);
            } else {
                rb.append("\t", st);
                tabs.add(new TabStop(d.page.contentWidth(), TabStop.RIGHT, '.'));
            }
            rb.append(num, st);
        }
        String id;
        do {
            id = "toc" + (++ids[0]);
        } while (d.indexOf(id) >= 0);
        Paragraph e = new Paragraph(id, rb.build()).withStyle("TOC" + level)
                .withIndents((level - 1) * 11f, 0, 0);
        return tabs.isEmpty() ? e : e.withTabs(tabs);
    }

    // the bookmark a link to the heading names: its first one, or the one update gives it
    private static String anchor(Paragraph p) {
        for (String name : p.bookmarks) {
            if (name.startsWith("_Toc")) {
                return name;
            }
        }
        return "_Toc" + p.id;
    }

    // the net number of multi-paragraph fields a paragraph opens (negative: closes)
    private static int marks(Paragraph p) {
        int n = 0;
        RichText t = p.text;
        for (int i = 0; i < t.runCount(); i++) {
            Inline o = t.runObject(i);
            if (o instanceof FieldMark) {
                FieldMark m = (FieldMark) o;
                if (m.isBegin()) {
                    n++;
                } else if (m.span == null || m.spanIndex == 2) {
                    n--;
                }
            }
        }
        return n;
    }

    /// Regenerates every unlocked table of contents in a document from its headings. A
    /// table's entries are replaced whole; its field marks, instruction and lock stay. With
    /// `\h`, a heading listed gets a `_Toc` bookmark for its entry to link to.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `pages`: the page of each heading, or null to number every entry 1
    ///
    /// #### Returns
    ///
    /// the updated document, or `d` itself when it has no table to update
    public static Document update(Document d, PageNumbers pages) {
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        int[] ids = new int[1];
        boolean changed = false;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            FieldMark begin = b instanceof Paragraph ? tocBegin((Paragraph) b) : null;
            if (begin == null || begin.locked) {
                continue;
            }
            int end = endOf(blocks, i);
            if (end < 0) {
                continue;
            }
            TableOfContents t = parse(begin.instruction);
            Document cur = d.withBlocks(blocks);
            List<Paragraph> entries = t.entries(cur, pages, ids);
            List<Block> fresh = new ArrayList<Block>();
            // marks read from an OpenDocument index carry its markup and stay; others are new
            FieldMark end0 = begin.odfXml != null ? endMark(blocks, end) : null;
            fresh.addAll(wrap(cur, entries, end0 != null ? begin
                    : new FieldMark(begin.instruction, begin.locked, null),
                    end0 != null ? end0 : new FieldMark(null, false, null), ids));
            keepIds(fresh, blocks.get(i).id(), blocks.get(end).id());
            for (int k = end; k >= i; k--) {
                blocks.remove(k);
            }
            blocks.addAll(i, fresh);
            if (t.hyperlinks) {
                anchorHeadings(blocks, t);
            }
            i += fresh.size() - 1;
            changed = true;
        }
        return changed ? d.withBlocks(blocks) : d;
    }

    /// Adds a table of contents to a document.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `at`: the block index it goes before
    ///
    /// - `instruction`: the `TOC` instruction, or null for [#DEFAULT_INSTRUCTION]
    ///
    /// - `pages`: the page of each heading, or null to number every entry 1
    ///
    /// #### Returns
    ///
    /// the document with the table
    public static Document insert(Document d, int at, String instruction, PageNumbers pages) {
        String ins = instruction == null || !isToc(instruction) ? DEFAULT_INSTRUCTION : instruction;
        TableOfContents t = parse(ins);
        int[] ids = new int[1];
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        List<Block> fresh = wrap(d, t.entries(d, pages, ids), new FieldMark(ins, false, null),
                new FieldMark(null, false, null), ids);
        blocks.addAll(Math.max(0, Math.min(at, blocks.size())), fresh);
        if (t.hyperlinks) {
            anchorHeadings(blocks, t);
        }
        return d.withBlocks(blocks);
    }

    /// Whether a document has a table of contents.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// true when a block opens a `TOC` field
    public static boolean has(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof Paragraph && tocBegin((Paragraph) b) != null) {
                return true;
            }
        }
        return false;
    }

    // the entries with the field's marks around them; a table with no entry keeps one
    // paragraph saying so, as Word does, so the field stays in the document
    private static List<Block> wrap(Document d, List<Paragraph> entries, FieldMark begin,
            FieldMark end, int[] ids) {
        List<Block> out = new ArrayList<Block>();
        if (entries.isEmpty()) {
            String id;
            do {
                id = "toc" + (++ids[0]);
            } while (d.indexOf(id) >= 0);
            entries = new ArrayList<Paragraph>();
            entries.add(new Paragraph(id, RichText.of("No table of contents entries found.")));
        }
        for (int k = 0; k < entries.size(); k++) {
            Paragraph e = entries.get(k);
            RichText text = e.text;
            if (k == 0) {
                text = RichText.of(begin, TextStyle.DEFAULT).append(text);
            }
            if (k == entries.size() - 1) {
                text = text.append(RichText.of(end, TextStyle.DEFAULT));
            }
            out.add(e.withText(text));
        }
        return out;
    }

    private static void anchorHeadings(List<Block> blocks, TableOfContents t) {
        int depth = 0;
        for (int i = 0; i < blocks.size(); i++) {
            if (!(blocks.get(i) instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) blocks.get(i);
            int before = depth;
            depth = Math.max(0, depth + marks(p));
            if (before > 0 || depth > 0 || t.levelOf(p) <= 0) {
                continue;
            }
            String name = anchor(p);
            if (!p.bookmarks.contains(name)) {
                List<String> names = new ArrayList<String>(p.bookmarks);
                names.add(name);
                blocks.set(i, p.withBookmarks(names));
            }
        }
    }

    private static FieldMark tocBeginOf(Paragraph p) {
        RichText t = p.text;
        for (int i = 0; i < t.runCount(); i++) {
            Inline o = t.runObject(i);
            if (o instanceof FieldMark && ((FieldMark) o).isBegin()
                    && isToc(((FieldMark) o).instruction)) {
                return (FieldMark) o;
            }
        }
        return null;
    }

    // the first and last entries take the ids of the blocks the table started and ended
    // with, so what a file wrapped around the table (Word's docPartObj content control) stays
    // around it; a table that ended in a block of its own keeps one
    private static void keepIds(List<Block> fresh, String firstId, String lastId) {
        Paragraph first = (Paragraph) fresh.get(0);
        fresh.set(0, first.withId(firstId));
        if (firstId.equals(lastId)) {
            return;
        }
        if (fresh.size() == 1) {
            Paragraph only = (Paragraph) fresh.get(0);
            RichText t = only.text;
            int cut = t.length() - 1;
            fresh.set(0, only.withText(t.substring(0, cut)));
            fresh.add(new Paragraph(lastId, t.substring(cut, t.length())));
        } else {
            int k = fresh.size() - 1;
            fresh.set(k, ((Paragraph) fresh.get(k)).withId(lastId));
        }
    }

    // the last end mark in a paragraph
    private static FieldMark endMark(List<Block> blocks, int at) {
        RichText t = ((Paragraph) blocks.get(at)).text;
        FieldMark last = null;
        for (int r = 0; r < t.runCount(); r++) {
            Inline o = t.runObject(r);
            if (o instanceof FieldMark && !((FieldMark) o).isBegin()) {
                last = (FieldMark) o;
            }
        }
        return last;
    }

    /// The `TOC` begin mark a paragraph holds, or null.
    static FieldMark tocBegin(Paragraph p) {
        return tocBeginOf(p);
    }

    // the block that closes the table opened at `start`, or -1
    static int endOf(List<Block> blocks, int start) {
        int depth = 0;
        for (int i = start; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (!(b instanceof Paragraph)) {
                continue;
            }
            RichText t = ((Paragraph) b).text;
            for (int r = 0; r < t.runCount(); r++) {
                Inline o = t.runObject(r);
                if (o instanceof FieldMark) {
                    FieldMark m = (FieldMark) o;
                    if (m.isBegin()) {
                        depth++;
                    } else if (m.span == null || m.spanIndex == 2) {
                        depth--;
                        if (depth == 0) {
                            return i;
                        }
                    }
                }
            }
        }
        return -1;
    }
}
