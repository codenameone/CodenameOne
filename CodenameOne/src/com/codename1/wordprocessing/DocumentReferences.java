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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The reference apparatus of a long document: captions numbered by `SEQ` fields, citations
/// (`CITATION` fields naming a [Source]) and the bibliography built from them, index entries
/// (`XE` fields) and the index, and authorities (`TA` fields) and the table of authorities.
///
/// The marks are fields, so every format that keeps fields keeps them. A generated table is a
/// run of paragraphs whose style starts with the table's style name -- the same convention as
/// the table of contents -- so updating one replaces that run in place.
public final class DocumentReferences {
    /// The paragraph style of a caption.
    public static final String CAPTION = "Caption";

    /// The style prefix of a generated index.
    public static final String INDEX = "Index";

    /// The style prefix of a generated table of figures.
    public static final String TABLE_OF_FIGURES = "TableofFigures";

    /// The style prefix of a generated table of authorities.
    public static final String TABLE_OF_AUTHORITIES = "TableofAuthorities";

    /// The style prefix of a generated bibliography.
    public static final String BIBLIOGRAPHY = "Bibliography";

    private static final String[] CITATION_STYLES = {"APA", "MLA", "IEEE"};

    private static final String[] AUTHORITY_CATEGORIES = {"Cases", "Statutes", "Other Authorities",
        "Rules", "Treatises", "Regulations", "Constitutional Provisions"};

    private DocumentReferences() {
    }

    /// The citation styles `Source.citation` knows.
    ///
    /// #### Returns
    ///
    /// a copy of the names
    public static String[] citationStyles() {
        String[] out = new String[CITATION_STYLES.length];
        System.arraycopy(CITATION_STYLES, 0, out, 0, out.length);
        return out;
    }

    /// The categories of a table of authorities, in `TA \c` order from 1.
    ///
    /// #### Returns
    ///
    /// a copy of the names
    public static String[] authorityCategories() {
        String[] out = new String[AUTHORITY_CATEGORIES.length];
        System.arraycopy(AUTHORITY_CATEGORIES, 0, out, 0, out.length);
        return out;
    }

    // ---- fields ----

    /// A citation of a source.
    ///
    /// #### Parameters
    ///
    /// - `source`: the source
    ///
    /// - `style`: the citation style
    ///
    /// - `number`: the source's position among the cited ones, for numbered styles
    ///
    /// #### Returns
    ///
    /// the field
    public static Field citation(Source source, String style, int number) {
        return new Field("CITATION " + source.tag, source.citation(style, number), false);
    }

    /// An index entry, hidden in the text. A colon separates a main entry from a subentry.
    ///
    /// #### Parameters
    ///
    /// - `term`: the entry
    ///
    /// #### Returns
    ///
    /// the field
    public static Field indexEntry(String term) {
        return new Field("XE \"" + unquote(term) + "\"", "", false);
    }

    /// A table of authorities entry, hidden in the text.
    ///
    /// #### Parameters
    ///
    /// - `longCitation`: the citation as the table lists it
    ///
    /// - `category`: the 1-based category, see `authorityCategories`
    ///
    /// #### Returns
    ///
    /// the field
    public static Field authority(String longCitation, int category) {
        return new Field("TA \\l \"" + unquote(longCitation) + "\" \\c " + category, "", false);
    }

    /// A caption number.
    ///
    /// #### Parameters
    ///
    /// - `label`: the sequence, such as `Figure` or `Table`
    ///
    /// - `number`: the number it shows
    ///
    /// #### Returns
    ///
    /// the field
    public static Field sequence(String label, int number) {
        return new Field("SEQ " + label + " \\* ARABIC", String.valueOf(number), false);
    }

    private static String unquote(String s) {
        return s.replace('"', '\'');
    }

    /// The first argument of a field: the tag of `CITATION tag`, the name of `SEQ Figure`, the
    /// term of `XE "term"`.
    ///
    /// #### Parameters
    ///
    /// - `f`: the field
    ///
    /// #### Returns
    ///
    /// the argument, empty when there is none
    public static String argument(Field f) {
        return OdtWriter.fieldArgument(f.instruction);
    }

    /// The value of a switch of a field: `switchValue(ta, 'l')` of `TA \l "x" \c 1` is `x`.
    ///
    /// #### Parameters
    ///
    /// - `f`: the field
    ///
    /// - `name`: the switch letter
    ///
    /// #### Returns
    ///
    /// the value, or null when the field has no such switch
    public static String switchValue(Field f, char name) {
        String s = f.instruction;
        int at = s.indexOf("\\" + name + " ");
        if (at < 0) {
            return null;
        }
        return OdtWriter.fieldArgument("x " + s.substring(at + 3));
    }

    // ---- walking ----

    /// Every paragraph of the body, those in table cells included, in reading order.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// the paragraphs
    public static List<Paragraph> paragraphs(Document d) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        collect(d.blocks, out);
        return out;
    }

    private static void collect(List<Block> blocks, List<Paragraph> out) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                out.add((Paragraph) b);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        collect(t.cell(r, c), out);
                    }
                }
            }
        }
    }

    /// The fields of a type in reading order, each with the paragraph it is in.
    private static List<Object[]> fields(Document d, String type) {
        List<Object[]> out = new ArrayList<Object[]>();
        for (Paragraph p : paragraphs(d)) {
            if (!p.text.hasObjects()) {
                continue;
            }
            for (int i = 0; i < p.text.length(); i++) {
                Inline o = p.text.objectAt(i);
                if (o instanceof Field && type.equals(((Field) o).type())) {
                    out.add(new Object[] {o, p, Integer.valueOf(i)});
                }
            }
        }
        return out;
    }

    private static int page(DocumentLayout layout, Paragraph p, int offset) {
        float[] r = layout == null ? null : layout.caretRect(new TextPosition(p.id, offset));
        return r == null ? 1 : (int) r[0] + 1;
    }

    // ---- captions ----

    /// The number the next caption of a sequence gets.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `label`: the sequence
    ///
    /// #### Returns
    ///
    /// one more than the captions of that sequence so far
    public static int nextNumber(Document d, String label) {
        int n = 0;
        for (Object[] f : fields(d, "SEQ")) {
            if (label.equals(argument((Field) f[0]))) {
                n++;
            }
        }
        return n + 1;
    }

    /// A caption paragraph: `Figure 3: text`, the number a `SEQ` field.
    ///
    /// #### Parameters
    ///
    /// - `id`: the paragraph id
    ///
    /// - `label`: the sequence
    ///
    /// - `number`: its number
    ///
    /// - `text`: the caption text
    ///
    /// #### Returns
    ///
    /// the paragraph
    public static Paragraph caption(String id, String label, int number, String text) {
        TextStyle st = TextStyle.DEFAULT.withSize(9).withItalic(true);
        RichText.Builder b = new RichText.Builder().append(label + " ", st)
                .append(sequence(label, number), st);
        if (text != null && text.length() > 0) {
            b.append(": " + text, st);
        }
        return new Paragraph(id, b.build()).withStyle(CAPTION);
    }

    /// Numbers every `SEQ` field of each sequence 1, 2, 3 in reading order, through the model so
    /// the change is one undoable step.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// #### Returns
    ///
    /// how many fields changed
    public static int renumber(DocumentModel m) {
        Map<String, Integer> counts = new TreeMap<String, Integer>();
        int changed = 0;
        m.beginGroup();
        try {
            for (Block b : new ArrayList<Block>(m.getDocument().blocks)) {
                if (!(b instanceof Paragraph)) {
                    continue;
                }
                Paragraph p = (Paragraph) b;
                RichText t = p.text;
                boolean touched = false;
                for (int i = 0; i < t.length() && t.hasObjects(); i++) {
                    Inline o = t.objectAt(i);
                    if (o instanceof Field && "SEQ".equals(((Field) o).type())) {
                        Field f = (Field) o;
                        String label = argument(f);
                        Integer c = counts.get(label);
                        int n = c == null ? 1 : c.intValue() + 1;
                        counts.put(label, Integer.valueOf(n));
                        if (!f.locked && !String.valueOf(n).equals(f.result)) {
                            t = t.withObject(i, f.withResult(String.valueOf(n)));
                            touched = true;
                            changed++;
                        }
                    }
                }
                if (touched) {
                    m.replaceParagraph(p.withText(t));
                }
            }
        } finally {
            m.endGroup();
        }
        return changed;
    }

    // ---- citations ----

    /// The sources cited, in the order of their first citation.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// the sources
    public static List<Source> cited(Document d) {
        List<Source> out = new ArrayList<Source>();
        for (Object[] f : fields(d, "CITATION")) {
            Source s = d.source(argument((Field) f[0]));
            if (s != null && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /// The style the citations are shown in, read from the first one; `APA` when there is none.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// `APA`, `MLA` or `IEEE`
    public static String citationStyle(Document d) {
        for (Object[] f : fields(d, "CITATION")) {
            Field x = (Field) f[0];
            Source s = d.source(argument(x));
            if (s == null) {
                continue;
            }
            List<Source> cited = cited(d);
            for (String style : CITATION_STYLES) {
                if (s.citation(style, cited.indexOf(s) + 1).equals(x.result)) {
                    return style;
                }
            }
        }
        return CITATION_STYLES[0];
    }

    /// Shows every citation in a style, and rebuilds the bibliography when there is one.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `style`: `APA`, `MLA` or `IEEE`
    public static void restyleCitations(DocumentModel m, String style) {
        m.beginGroup();
        try {
            Document d = m.getDocument();
            List<Source> cited = cited(d);
            for (Block b : new ArrayList<Block>(d.blocks)) {
                if (!(b instanceof Paragraph)) {
                    continue;
                }
                Paragraph p = (Paragraph) b;
                RichText t = p.text;
                boolean touched = false;
                for (int i = 0; i < t.length() && t.hasObjects(); i++) {
                    Inline o = t.objectAt(i);
                    if (o instanceof Field && "CITATION".equals(((Field) o).type())) {
                        Source s = d.source(argument((Field) o));
                        if (s != null) {
                            touched = true;
                            t = t.withObject(i, ((Field) o).withResult(s.citation(style,
                                    cited.indexOf(s) + 1)));
                        }
                    }
                }
                if (touched) {
                    m.replaceParagraph(p.withText(t));
                }
            }
            if (has(m.getDocument(), BIBLIOGRAPHY)) {
                replace(m, BIBLIOGRAPHY, bibliography(m, style), 0);
            }
        } finally {
            m.endGroup();
        }
    }

    /// The bibliography: a heading and an entry for every cited source, or every source when
    /// none is cited yet.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model, for paragraph ids
    ///
    /// - `style`: the citation style
    ///
    /// #### Returns
    ///
    /// the paragraphs
    public static List<Paragraph> bibliography(DocumentModel m, String style) {
        Document d = m.getDocument();
        List<Source> list = cited(d);
        if (list.isEmpty()) {
            list = d.sources;
        }
        List<Paragraph> out = new ArrayList<Paragraph>();
        String title = "MLA".equals(style) ? "Works Cited" : "References";
        out.add(new Paragraph(m.newId('p'), RichText.of(title, TextStyle.DEFAULT.withSize(14)
                .withBold(true))).withStyle(BIBLIOGRAPHY + "Heading"));
        int n = 0;
        for (Source s : list) {
            n++;
            out.add(new Paragraph(m.newId('p'), RichText.of(s.entry(style, n),
                    TextStyle.DEFAULT)).withStyle(BIBLIOGRAPHY).withIndents(18, -18, 0));
        }
        return out;
    }

    // ---- generated tables ----

    /// The index: one line per entry, sorted, with the pages its `XE` fields are on.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `layout`: the layout pages are read from, or null to give every entry page 1
    ///
    /// #### Returns
    ///
    /// the paragraphs; empty when the document has no index entries
    public static List<Paragraph> index(DocumentModel m, DocumentLayout layout) {
        Map<String, List<Integer>> pages = new TreeMap<String, List<Integer>>();
        for (Object[] f : fields(m.getDocument(), "XE")) {
            String term = argument((Field) f[0]);
            if (term.length() == 0) {
                continue;
            }
            String key = sortKey(term);
            List<Integer> on = pages.get(key);
            if (on == null) {
                on = new ArrayList<Integer>();
                pages.put(key, on);
            }
            Integer pg = Integer.valueOf(page(layout, (Paragraph) f[1], ((Integer) f[2]).intValue()));
            if (!on.contains(pg)) {
                on.add(pg);
            }
        }
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (Map.Entry<String, List<Integer>> e : pages.entrySet()) {
            String term = unkey(e.getKey());
            int colon = term.indexOf(':');
            boolean sub = colon > 0;
            StringBuilder b = new StringBuilder(sub ? term.substring(colon + 1).trim() : term);
            for (Integer pg : e.getValue()) {
                b.append(", ").append(pg.intValue());
            }
            out.add(new Paragraph(m.newId('p'), RichText.of(b.toString(), TextStyle.DEFAULT))
                    .withStyle(INDEX + (sub ? "2" : "1")).withIndents(sub ? 18 : 0, 0, 0));
        }
        return out;
    }

    /// The table of figures: one line per caption of a sequence, with its page.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `label`: the sequence, such as `Figure`
    ///
    /// - `layout`: the layout pages are read from, or null
    ///
    /// #### Returns
    ///
    /// the paragraphs; empty when there are no such captions
    public static List<Paragraph> tableOfFigures(DocumentModel m, String label, DocumentLayout layout) {
        Document d = m.getDocument();
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (Object[] f : fields(d, "SEQ")) {
            Paragraph p = (Paragraph) f[1];
            if (!label.equals(argument((Field) f[0])) || p.style.startsWith(TABLE_OF_FIGURES)) {
                continue;
            }
            out.add(leader(m, d, p.text.displayText(), page(layout, p, 0), TABLE_OF_FIGURES));
        }
        return out;
    }

    /// The table of authorities: a heading per category, then each authority with its pages.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `layout`: the layout pages are read from, or null
    ///
    /// #### Returns
    ///
    /// the paragraphs; empty when there are no authorities
    public static List<Paragraph> tableOfAuthorities(DocumentModel m, DocumentLayout layout) {
        Document d = m.getDocument();
        List<Map<String, List<Integer>>> byCategory = new ArrayList<Map<String, List<Integer>>>();
        while (byCategory.size() < AUTHORITY_CATEGORIES.length) {
            byCategory.add(new TreeMap<String, List<Integer>>());
        }
        for (Object[] f : fields(d, "TA")) {
            Field x = (Field) f[0];
            String cite = switchValue(x, 'l');
            if (cite == null || cite.length() == 0) {
                continue;
            }
            int cat = 1;
            String c = switchValue(x, 'c');
            if (c != null) {
                try {
                    cat = Integer.parseInt(c.trim());
                } catch (NumberFormatException e) {
                    cat = 1;
                }
            }
            cat = Math.max(1, Math.min(AUTHORITY_CATEGORIES.length, cat));
            Map<String, List<Integer>> map = byCategory.get(cat - 1);
            String key = sortKey(cite);
            List<Integer> on = map.get(key);
            if (on == null) {
                on = new ArrayList<Integer>();
                map.put(key, on);
            }
            Integer pg = Integer.valueOf(page(layout, (Paragraph) f[1], ((Integer) f[2]).intValue()));
            if (!on.contains(pg)) {
                on.add(pg);
            }
        }
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (int i = 0; i < AUTHORITY_CATEGORIES.length; i++) {
            Map<String, List<Integer>> map = byCategory.get(i);
            if (map.isEmpty()) {
                continue;
            }
            out.add(new Paragraph(m.newId('p'), RichText.of(AUTHORITY_CATEGORIES[i],
                    TextStyle.DEFAULT.withBold(true))).withStyle(TABLE_OF_AUTHORITIES + "Heading"));
            for (Map.Entry<String, List<Integer>> e : map.entrySet()) {
                StringBuilder pages = new StringBuilder();
                for (Integer pg : e.getValue()) {
                    if (pages.length() > 0) {
                        pages.append(", ");
                    }
                    pages.append(pg.intValue());
                }
                out.add(leader(m, d, unkey(e.getKey()), pages.toString(), TABLE_OF_AUTHORITIES));
            }
        }
        return out;
    }

    private static Paragraph leader(DocumentModel m, Document d, String text, Object page,
            String style) {
        List<TabStop> tabs = new ArrayList<TabStop>();
        tabs.add(new TabStop(d.page.contentWidth(), TabStop.RIGHT, '.'));
        return new Paragraph(m.newId('p'), RichText.of(text + "\t" + page, TextStyle.DEFAULT))
                .withStyle(style).withTabs(tabs);
    }

    /// Whether the document has a generated table of a style.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `style`: the table's style prefix
    ///
    /// #### Returns
    ///
    /// true when a paragraph has that style
    public static boolean has(Document d, String style) {
        for (Block b : d.blocks) {
            if (b instanceof Paragraph && ((Paragraph) b).style.startsWith(style)) {
                return true;
            }
        }
        return false;
    }

    /// Replaces a generated table with new entries, where the old one was, or inserts it at a
    /// block index when there was none. One undoable step.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `style`: the table's style prefix
    ///
    /// - `entries`: the new paragraphs
    ///
    /// - `at`: where a new table goes
    public static void replace(DocumentModel m, String style, List<Paragraph> entries, int at) {
        m.beginGroup();
        try {
            int where = -1;
            for (int i = m.size() - 1; i >= 0; i--) {
                Block b = m.getBlock(i);
                if (b instanceof Paragraph && ((Paragraph) b).style.startsWith(style)) {
                    m.removeBlock(i);
                    where = i;
                }
            }
            if (where < 0) {
                where = Math.max(0, Math.min(at, m.size()));
            }
            for (int i = 0; i < entries.size(); i++) {
                m.insertBlock(Math.min(where + i, m.size()), entries.get(i));
            }
        } finally {
            m.endGroup();
        }
    }

    /// A key that sorts without regard to ASCII case, then exactly: the folded text, a
    /// separator, the text itself.
    private static String sortKey(String s) {
        StringBuilder b = new StringBuilder(s.length() * 2 + 1);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return b.append((char) 1).append(s).toString();
    }

    private static String unkey(String key) {
        return key.substring(key.indexOf((char) 1) + 1);
    }
}
