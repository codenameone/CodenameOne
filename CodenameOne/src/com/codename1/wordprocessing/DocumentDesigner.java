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

/// The design wizard: reads what each block of a document is -- title, heading, body, list,
/// quote, caption, figure, table -- including paragraphs that only look like headings, and
/// restyles the document by a `DesignSystem`'s rules. The result uses named styles
/// (`Heading1`..`Heading6`, `Title`, `Quote`, and the defined `Body Text` and `Caption`), so
/// a DOCX or ODT export stays editable, and it is one new `Document`, so setting it on a
/// `DocumentModel` is one undoable edit:
///
/// ```java
/// DocumentModel model = new DocumentModel(new Document());
/// DocumentDesigner.apply(model, DesignSystem.CLASSIC);
/// ```
public final class DocumentDesigner {
    /// An empty paragraph.
    public static final int EMPTY = 0;

    /// Running text.
    public static final int BODY = 1;

    /// The document's title.
    public static final int TITLE = 2;

    /// A heading; its level is in `Analysis.level`.
    public static final int HEADING = 3;

    /// A list item.
    public static final int LIST = 4;

    /// A block quotation.
    public static final int QUOTE = 5;

    /// A figure or table caption.
    public static final int CAPTION = 6;

    /// A paragraph holding only a picture or other object.
    public static final int FIGURE = 7;

    /// A table.
    public static final int TABLE = 8;

    /// Preformatted code.
    public static final int CODE = 9;

    /// Any other block, left as it is.
    public static final int OTHER = 10;

    /// The paragraph style the designer gives running text.
    public static final String BODY_STYLE = "Body Text";

    /// The paragraph style the designer gives captions.
    public static final String CAPTION_STYLE = "Caption";

    private DocumentDesigner() {
    }

    /// What each top-level block of a document is.
    public static final class Analysis {
        private final int[] roles;
        private final int[] levels;
        private final boolean[] inferred;

        /// The body size the document mostly uses.
        public final float bodySize;

        Analysis(int n, float bodySize) {
            roles = new int[n];
            levels = new int[n];
            inferred = new boolean[n];
            this.bodySize = bodySize;
        }

        /// The number of blocks analysed.
        ///
        /// #### Returns
        ///
        /// the count
        public int size() {
            return roles.length;
        }

        /// A block's role: `BODY`, `HEADING` and the other constants.
        ///
        /// #### Parameters
        ///
        /// - `index`: the block index
        ///
        /// #### Returns
        ///
        /// the role
        public int role(int index) {
            return roles[index];
        }

        /// A heading's level after hierarchy repair, 1 to 6; 0 for anything else.
        ///
        /// #### Parameters
        ///
        /// - `index`: the block index
        ///
        /// #### Returns
        ///
        /// the level
        public int level(int index) {
            return levels[index];
        }

        /// True when a block was recognised by how it looks rather than its style: a bold or
        /// enlarged short line with no heading style.
        ///
        /// #### Parameters
        ///
        /// - `index`: the block index
        ///
        /// #### Returns
        ///
        /// true for an inferred role
        public boolean isInferred(int index) {
            return inferred[index];
        }

        /// How many blocks have a role.
        ///
        /// #### Parameters
        ///
        /// - `role`: the role
        ///
        /// #### Returns
        ///
        /// the count
        public int count(int role) {
            int n = 0;
            for (int r : roles) {
                if (r == role) {
                    n++;
                }
            }
            return n;
        }
    }

    /// Reads the structure of a document.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// #### Returns
    ///
    /// the analysis
    public static Analysis analyse(Document doc) {
        int n = doc.blocks.size();
        Analysis a = new Analysis(n, bodySize(doc));
        float[] fakeSize = new float[n];
        List<Float> sizes = new ArrayList<Float>();
        for (int i = 0; i < n; i++) {
            Block b = doc.blocks.get(i);
            if (b instanceof Table) {
                a.roles[i] = TABLE;
                continue;
            }
            if (!(b instanceof Paragraph)) {
                a.roles[i] = OTHER;
                continue;
            }
            Paragraph p = (Paragraph) b;
            String text = p.plainText().trim();
            if ("Title".equals(p.style)) {
                a.roles[i] = TITLE;
            } else if (p.headingLevel() > 0) {
                a.roles[i] = HEADING;
                a.levels[i] = p.headingLevel();
            } else if (text.length() == 0) {
                a.roles[i] = p.text.hasObjects() ? FIGURE : EMPTY;
            } else if ("Code".equals(p.style)) {
                a.roles[i] = CODE;
            } else if (p.list.length() > 0) {
                a.roles[i] = LIST;
            } else if ("Quote".equals(p.style) || p.indent > 0 && allItalic(p.text)) {
                a.roles[i] = QUOTE;
            } else if (isCaption(text)) {
                a.roles[i] = CAPTION;
            } else if (looksLikeHeading(p, text, a.bodySize) && nextHasText(doc, i)) {
                a.roles[i] = HEADING;
                a.inferred[i] = true;
                fakeSize[i] = maxSize(p.text, a.bodySize);
                Float key = Float.valueOf(fakeSize[i]);
                if (!sizes.contains(key)) {
                    sizes.add(key);
                }
            } else {
                a.roles[i] = BODY;
            }
        }
        // the first line, when it is the largest inferred heading and nothing is a title, is
        // the title
        int first = 0;
        while (first < n && a.roles[first] == EMPTY) {
            first++;
        }
        if (a.count(TITLE) == 0 && first < n && a.inferred[first] && !sizes.isEmpty()
                && fakeSize[first] >= largest(sizes) && fakeSize[first] > a.bodySize
                && moreHeadingsAfter(a, first)) {
            a.roles[first] = TITLE;
            a.levels[first] = 0;
            if (!sameSizeHeading(a, fakeSize, first)) {
                sizes.remove(Float.valueOf(fakeSize[first]));
            }
        }
        // a fake heading's level is the rank of its size among the other fake headings'
        // sizes; a numbered one ("2.1 Scope") takes its depth from the number. Styled
        // headings keep theirs, and the repair below closes any gap between the two kinds
        for (int i = 0; i < n; i++) {
            if (!a.inferred[i] || a.roles[i] != HEADING) {
                continue;
            }
            int rank = 0;
            for (Float f : sizes) {
                if (f.floatValue() > fakeSize[i]) {
                    rank++;
                }
            }
            int depth = numberDepth(((Paragraph) doc.blocks.get(i)).plainText().trim());
            a.levels[i] = Math.min(6, depth > 0 ? depth : rank + 1);
        }
        repairLevels(a);
        return a;
    }

    private static boolean sameSizeHeading(Analysis a, float[] fakeSize, int title) {
        for (int j = 0; j < fakeSize.length; j++) {
            if (j != title && a.inferred[j] && fakeSize[j] == fakeSize[title]) {
                return true;
            }
        }
        return false;
    }

    private static boolean moreHeadingsAfter(Analysis a, int i) {
        for (int j = i + 1; j < a.roles.length; j++) {
            if (a.roles[j] == HEADING) {
                return true;
            }
        }
        return false;
    }

    private static float largest(List<Float> sizes) {
        float m = 0;
        for (Float f : sizes) {
            m = Math.max(m, f.floatValue());
        }
        return m;
    }

    // no skipped levels: the shallowest level used becomes 1 and each heading is at most one
    // deeper than the one before it
    private static void repairLevels(Analysis a) {
        int min = 7;
        for (int i = 0; i < a.roles.length; i++) {
            if (a.roles[i] == HEADING) {
                min = Math.min(min, a.levels[i]);
            }
        }
        if (min == 7) {
            return;
        }
        int prev = 0;
        for (int i = 0; i < a.roles.length; i++) {
            if (a.roles[i] == HEADING) {
                int l = a.levels[i] - min + 1;
                if (l > prev + 1) {
                    l = prev + 1;
                }
                a.levels[i] = l;
                prev = l;
            }
        }
    }

    private static int numberDepth(String text) {
        int i = 0;
        int depth = 0;
        while (i < text.length()) {
            int start = i;
            while (i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
                i++;
            }
            if (i == start) {
                break;
            }
            depth++;
            if (i < text.length() && text.charAt(i) == '.') {
                i++;
            }
            if (i >= text.length() || text.charAt(i) == ' ') {
                return Math.min(6, depth);
            }
        }
        return 0;
    }

    private static boolean nextHasText(Document doc, int i) {
        for (int j = i + 1; j < doc.blocks.size(); j++) {
            Block b = doc.blocks.get(j);
            if (!(b instanceof Paragraph) || ((Paragraph) b).plainText().trim().length() > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean looksLikeHeading(Paragraph p, String text, float body) {
        if (text.length() > 90 || words(text) > 12) {
            return false;
        }
        char last = text.charAt(text.length() - 1);
        if (last == '.' || last == ',' || last == ';') {
            return false;
        }
        return allBold(p.text) || maxSize(p.text, body) >= body * 1.15f;
    }

    private static int words(String s) {
        int n = 0;
        boolean in = false;
        for (int i = 0; i < s.length(); i++) {
            boolean ws = s.charAt(i) <= ' ';
            if (!ws && !in) {
                n++;
            }
            in = !ws;
        }
        return n;
    }

    private static boolean isCaption(String text) {
        return text.length() < 200 && (prefixedNumber(text, "Figure ") || prefixedNumber(text, "Fig. ")
                || prefixedNumber(text, "Table ") || prefixedNumber(text, "Chart "));
    }

    private static boolean prefixedNumber(String text, String prefix) {
        return text.length() > prefix.length() && text.regionMatches(true, 0, prefix, 0, prefix.length())
                && Character.isDigit(text.charAt(prefix.length()));
    }

    private static boolean allBold(RichText t) {
        boolean any = false;
        for (int i = 0; i < t.runCount(); i++) {
            if (t.runText(i) == null || t.runText(i).trim().length() == 0) {
                continue;
            }
            if (!t.runStyle(i).bold) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private static boolean allItalic(RichText t) {
        boolean any = false;
        for (int i = 0; i < t.runCount(); i++) {
            if (t.runText(i) == null || t.runText(i).trim().length() == 0) {
                continue;
            }
            if (!t.runStyle(i).italic) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private static float maxSize(RichText t, float body) {
        float m = 0;
        for (int i = 0; i < t.runCount(); i++) {
            m = Math.max(m, t.runStyle(i).size > 0 ? t.runStyle(i).size : body);
        }
        return m == 0 ? body : m;
    }

    // the size carrying the most characters among unstyled, non-list paragraphs
    private static float bodySize(Document doc) {
        List<Float> sizes = new ArrayList<Float>();
        List<Integer> counts = new ArrayList<Integer>();
        for (Block b : doc.blocks) {
            if (!(b instanceof Paragraph) || ((Paragraph) b).headingLevel() > 0) {
                continue;
            }
            RichText t = ((Paragraph) b).text;
            for (int i = 0; i < t.runCount(); i++) {
                String s = t.runText(i);
                float size = t.runStyle(i).size;
                if (s == null || size <= 0) {
                    continue;
                }
                Float key = Float.valueOf(size);
                int at = sizes.indexOf(key);
                if (at < 0) {
                    sizes.add(key);
                    counts.add(Integer.valueOf(s.length()));
                } else {
                    counts.set(at, Integer.valueOf(counts.get(at).intValue() + s.length()));
                }
            }
        }
        float best = 11;
        int most = 0;
        for (int i = 0; i < sizes.size(); i++) {
            if (counts.get(i).intValue() > most) {
                most = counts.get(i).intValue();
                best = sizes.get(i).floatValue();
            }
        }
        return best;
    }

    /// Restyles a document by a design, with the fonts the design prefers.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `design`: the design
    ///
    /// #### Returns
    ///
    /// the designed document
    public static Document apply(Document doc, DesignSystem design) {
        return apply(doc, design, null);
    }

    /// Restyles the document of a model as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model
    ///
    /// - `design`: the design
    public static void apply(DocumentModel model, DesignSystem design) {
        model.setDocument(apply(model.getDocument(), design, null));
    }

    /// Restyles a document by a design.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `design`: the design
    ///
    /// - `fonts`: the font families the target can carry, or null for any; each of the
    ///   design's fonts falls back along its stack to one of these
    ///
    /// #### Returns
    ///
    /// the designed document
    public static Document apply(Document doc, DesignSystem design, String[] fonts) {
        Analysis a = analyse(doc);
        String headFont = design.headingFont(fonts);
        String bodyFont = design.bodyFont(fonts);
        float u = design.unit();
        float lines = design.lineSpacing();
        List<Block> out = new ArrayList<Block>();
        for (int i = 0; i < doc.blocks.size(); i++) {
            Block b = doc.blocks.get(i);
            int role = a.role(i);
            if (role == TABLE) {
                out.add(table((Table) b, design, bodyFont, u));
                continue;
            }
            if (!(b instanceof Paragraph) || role == OTHER || role == CODE) {
                out.add(b);
                continue;
            }
            Paragraph p = (Paragraph) b;
            boolean lastOfList = role == LIST && (i + 1 >= doc.blocks.size() || a.role(i + 1) != LIST);
            out.add(paragraph(p, role, a.level(i), lastOfList, design, headFont, bodyFont, u, lines));
        }
        List<StyleDef> styles = new ArrayList<StyleDef>();
        for (StyleDef s : doc.styles) {
            if (!BODY_STYLE.equals(s.name) && !CAPTION_STYLE.equals(s.name)) {
                styles.add(s);
            }
        }
        styles.add(new StyleDef(BODY_STYLE, bodyFont, design.baseSize, design.textColor, false, false, false));
        styles.add(new StyleDef(CAPTION_STYLE, bodyFont, captionSize(design), design.mutedColor,
                false, true, false));
        DocTheme t = doc.theme == null ? DocTheme.OFFICE : doc.theme;
        int[] colors = new int[DocTheme.COLORS];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = t.color(i);
        }
        colors[DocTheme.ACCENT1] = design.headingColor;
        return doc.withBlocks(out).withStyles(styles).withPage(page(doc.page, design))
                .withTheme(DocTheme.of(design.name, colors, headFont, bodyFont));
    }

    private static float captionSize(DesignSystem d) {
        return Math.round(d.baseSize * 0.85f * 2) / 2f;
    }

    /// The margins that bring the body's line length to the design's measure: equal side
    /// margins, never under half an inch, and top and bottom on the baseline unit.
    private static PageSpec page(PageSpec page, DesignSystem d) {
        float measure = d.measure * d.baseSize * d.charWidth;
        if (page.columns <= 1 && page.width > page.height && page.width - measure > page.width / 2) {
            // a wide landscape page: one measure would leave margins wider than the text, so
            // the body runs in two columns of that measure instead
            page = page.withColumns(2, page.columnGap);
        }
        float target = d.measure * d.baseSize * d.charWidth * Math.max(1, page.columns)
                + page.columnGap * (Math.max(1, page.columns) - 1);
        float side = Math.max(36, (page.width - target) / 2);
        float u = d.unit();
        float vert = Math.max(36, Math.round(Math.min(side, 72) / u) * u);
        return page.withMargins(vert, side, vert, side);
    }

    /// The characters per line of a document's body under a design: text width over the
    /// design's average character width.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `design`: the design
    ///
    /// #### Returns
    ///
    /// the characters per line of one column
    public static float charsPerLine(Document doc, DesignSystem design) {
        PageSpec p = doc.page;
        int cols = Math.max(1, p.columns);
        float w = (p.width - p.left - p.right - p.columnGap * (cols - 1)) / cols;
        return w / (design.baseSize * design.charWidth);
    }

    private static Paragraph paragraph(Paragraph p, int role, int level, boolean lastOfList,
            DesignSystem d, String headFont, String bodyFont, float u, float lines) {
        String style;
        final String font;
        final float size;
        final int color;
        final int weight; // 1 bold, 0 keep, -1 regular
        final boolean italic;
        float before = 0;
        float after = u;
        float spacing = lines;
        boolean keep = false;
        String align = p.align;
        float indent = p.indent;
        switch (role) {
            case TITLE:
                style = "Title";
                font = headFont;
                size = d.headingSize(0);
                color = d.headingColor;
                weight = d.boldHeadings ? 1 : -1;
                italic = false;
                after = 4 * u;
                spacing = 1.1f;
                keep = true;
                align = null;
                indent = 0;
                break;
            case HEADING:
                style = "Heading" + level;
                font = headFont;
                size = d.headingSize(level);
                color = d.headingColor;
                weight = d.boldHeadings || level >= 3 ? 1 : -1;
                italic = level >= 5;
                before = level == 1 ? 4 * u : level == 2 ? 3 * u : 2 * u;
                after = u;
                spacing = 1.1f;
                keep = true;
                align = null;
                indent = 0;
                break;
            case QUOTE:
                style = "Quote";
                font = bodyFont;
                size = d.baseSize;
                color = d.accentColor;
                weight = 0;
                italic = true;
                before = u;
                after = 2 * u;
                indent = 4 * u;
                align = null;
                break;
            case CAPTION:
                style = CAPTION_STYLE;
                font = bodyFont;
                size = captionSize(d);
                color = d.mutedColor;
                weight = 0;
                italic = true;
                after = 2 * u;
                align = Paragraph.CENTER;
                break;
            case FIGURE:
                style = p.style;
                font = bodyFont;
                size = d.baseSize;
                color = d.textColor;
                weight = 0;
                italic = false;
                before = u;
                after = u;
                spacing = 1;
                align = Paragraph.CENTER;
                keep = true;
                break;
            case LIST:
                style = BODY_STYLE;
                font = bodyFont;
                size = d.baseSize;
                color = d.textColor;
                weight = 0;
                italic = false;
                after = lastOfList ? 2 * u : 0;
                indent = 0;
                break;
            default:
                style = role == EMPTY ? p.style : BODY_STYLE;
                font = bodyFont;
                size = d.baseSize;
                color = d.textColor;
                weight = 0;
                italic = false;
                after = 2 * u;
                align = d.justify ? Paragraph.JUSTIFY : null;
                break;
        }
        final boolean forceItalic = italic;
        RichText text = p.text.restyle(0, p.text.length(), new RichText.StyleMapper() {
            @Override
            public TextStyle map(TextStyle s) {
                TextStyle r = s.withFont(font).withSize(size);
                if (s.link.length() == 0) {
                    r = r.withColor(color);
                }
                if (weight != 0) {
                    r = r.withBold(weight > 0);
                }
                if (forceItalic) {
                    r = r.withItalic(true);
                }
                return r;
            }
        });
        return p.withStyle(style).withText(text).withSpacing(before, after, spacing)
                .withKeepNext(keep).withAlign(align).withIndent(indent);
    }

    private static Table table(Table t, DesignSystem d, final String bodyFont, float u) {
        Table out = t.withHeaderRows(Math.max(1, t.headerRows));
        int rows = t.rows();
        int cols = t.columns();
        int head = out.headerRows;
        boolean[] numeric = new boolean[cols];
        for (int c = 0; c < cols; c++) {
            boolean any = false;
            boolean all = true;
            for (int r = head; r < rows && all; r++) {
                if (t.covered(r, c)) {
                    continue;
                }
                String s = t.cellText(r, c).trim();
                if (s.length() == 0) {
                    continue;
                }
                any = true;
                all = isNumber(s);
            }
            numeric[c] = any && all;
        }
        final float size = Math.round(d.baseSize * 0.9f * 2) / 2f;
        final int textColor = d.textColor;
        for (int r = 0; r < rows; r++) {
            final boolean header = r < head;
            int fill = header ? d.headerFill : (r - head) % 2 != 0 ? d.bandFill : -1;
            for (int c = 0; c < cols; c++) {
                if (t.covered(r, c)) {
                    continue;
                }
                List<Block> cell = new ArrayList<Block>();
                for (Block b : t.cell(r, c)) {
                    if (b instanceof Paragraph) {
                        Paragraph p = (Paragraph) b;
                        RichText text = p.text.restyle(0, p.text.length(), new RichText.StyleMapper() {
                            @Override
            public TextStyle map(TextStyle s) {
                                TextStyle x = s.withFont(bodyFont).withSize(size);
                                x = s.link.length() == 0 ? x.withColor(textColor) : x;
                                return header ? x.withBold(true) : x;
                            }
                        });
                        p = p.withText(text).withSpacing(u / 2, u / 2, 1.15f)
                                .withAlign(numeric[c] ? Paragraph.RIGHT : null);
                        cell.add(p);
                    } else {
                        cell.add(b);
                    }
                }
                out = out.withCell(r, c, cell);
                Table.CellFormat f = out.cellFormat(r, c).withShading(fill);
                // no rules at all: the header fill and the bands carry the rows, which reads
                // cleaner than any grid and leaves no vertical rule
                f = f.withBorder(0, d.headerFill);
                out = out.withCellFormat(r, c, f);
            }
        }
        return out;
    }

    private static boolean isNumber(String s) {
        int digits = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                digits++;
            } else if ("+-.,%$()\u20ac\u00a3 ".indexOf(ch) < 0) {
                return false;
            }
        }
        return digits > 0;
    }
}
