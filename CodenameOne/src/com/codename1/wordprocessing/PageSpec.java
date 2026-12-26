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

/// Immutable page geometry in points: paper size and the four margins.
public final class PageSpec {
    /// ISO A4 with 0.75 inch margins.
    public static final PageSpec A4 = new PageSpec(595.28f, 841.89f, 54, 54, 54, 54);

    /// US Letter with one inch margins.
    public static final PageSpec LETTER = new PageSpec(612, 792, 72, 72, 72, 72);

    /// The paper width.
    public final float width;

    /// The paper height.
    public final float height;

    /// The top margin.
    public final float top;

    /// The right margin.
    public final float right;

    /// The bottom margin.
    public final float bottom;

    /// The left margin.
    public final float left;

    /// Creates a page.
    ///
    /// #### Parameters
    ///
    /// - `width`: the paper width, at least one inch
    ///
    /// - `height`: the paper height, at least one inch
    ///
    /// - `top`: the top margin
    ///
    /// - `right`: the right margin
    ///
    /// - `bottom`: the bottom margin
    ///
    /// - `left`: the left margin
    public PageSpec(float width, float height, float top, float right, float bottom, float left) {
        this(width, height, top, right, bottom, left, 1, 36, -1, 0, 0, NUMBER_DECIMAL, 1, -1, -1, 0, VALIGN_TOP, 0, 0, 0);
    }

    /// The geometry of a text box rather than a sheet of paper: a slide's text frame or table,
    /// a shape's label. Unlike a page it may be narrower than an inch -- a caption beside an
    /// icon is -- so the one-inch floor of the public constructor does not apply.
    ///
    /// #### Parameters
    ///
    /// - `width`: the box width, more than its side insets together
    ///
    /// - `height`: the box height, more than its top and bottom insets together
    ///
    /// - `top`: the top inset
    ///
    /// - `right`: the right inset
    ///
    /// - `bottom`: the bottom inset
    ///
    /// - `left`: the left inset
    ///
    /// #### Returns
    ///
    /// the geometry
    public static PageSpec box(float width, float height, float top, float right, float bottom, float left) {
        return new PageSpec(width, height, top, right, bottom, left, 1, 0, -1, 0, 0, NUMBER_DECIMAL, 1, -1, -1, 0,
                VALIGN_TOP, 0, 0, 0, 0);
    }

    /// A text box's geometry whose text runs in columns: a column fills to the box's
    /// bottom before the next one starts, as a slide's multi-column text box does.
    ///
    /// #### Parameters
    ///
    /// - `width`: the box width, more than its side insets together
    ///
    /// - `height`: the box height, more than its top and bottom insets together
    ///
    /// - `top`: the top inset
    ///
    /// - `right`: the right inset
    ///
    /// - `bottom`: the bottom inset
    ///
    /// - `left`: the left inset
    ///
    /// - `columns`: the number of columns
    ///
    /// - `columnGap`: the space between two columns in points
    ///
    /// #### Returns
    ///
    /// the geometry
    public static PageSpec box(float width, float height, float top, float right, float bottom, float left,
            int columns, float columnGap) {
        return new PageSpec(width, height, top, right, bottom, left, columns, columnGap, -1, 0, 0, NUMBER_DECIMAL,
                1, -1, -1, 0, VALIGN_TOP, 0, 0, 0, 0);
    }

    private PageSpec(float width, float height, float top, float right, float bottom, float left,
            int columns, float columnGap, int pageColor, float borderWidth, int borderColor,
            int numberFormat, int numberStart, float headerDistance, float footerDistance,
            int lineNumbers, int verticalAlign, int linesPerPage, int charsPerLine, int textFlags) {
        this(width, height, top, right, bottom, left, columns, columnGap, pageColor, borderWidth, borderColor,
                numberFormat, numberStart, headerDistance, footerDistance, lineNumbers, verticalAlign,
                linesPerPage, charsPerLine, textFlags, 72);
    }

    // minimum: the smallest width and height accepted; a page an inch, a text box anything
    private PageSpec(float width, float height, float top, float right, float bottom, float left,
            int columns, float columnGap, int pageColor, float borderWidth, int borderColor,
            int numberFormat, int numberStart, float headerDistance, float footerDistance,
            int lineNumbers, int verticalAlign, int linesPerPage, int charsPerLine, int textFlags,
            float minimum) {
        if (!ok(width) || !ok(height) || !ok(top) || !ok(right) || !ok(bottom) || !ok(left)
                || width < minimum || height < minimum || width <= 0 || height <= 0
                || top + bottom >= height || left + right >= width) {
            throw new IllegalArgumentException("Invalid page geometry");
        }
        this.linesPerPage = Math.max(0, Math.min(200, linesPerPage));
        this.charsPerLine = Math.max(0, Math.min(200, charsPerLine));
        this.textFlags = textFlags & (HYPHENATE | COMPRESS_PUNCTUATION | RTL | RTL_GUTTER);
        this.width = width;
        this.height = height;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.left = left;
        // every column keeps at least 36 points of text, whatever a file asks for
        float body = width - left - right;
        float gap = Float.isNaN(columnGap) ? 36 : Math.max(0, Math.min(144, columnGap));
        int n = Math.max(1, Math.min(12, columns));
        while (n > 1 && (body - gap * (n - 1)) / n < 36) {
            n--;
        }
        this.columns = n;
        this.columnGap = gap;
        this.pageColor = pageColor < 0 ? -1 : pageColor & 0xffffff;
        this.borderWidth = ok(borderWidth) ? Math.min(12, borderWidth) : 0;
        this.borderColor = borderColor & 0xffffff;
        this.numberFormat = numberFormat < NUMBER_DECIMAL || numberFormat > NUMBER_UPPER_LETTER
                ? NUMBER_DECIMAL : numberFormat;
        this.numberStart = Math.max(0, numberStart);
        this.headerDistance = distance(headerDistance, top);
        this.footerDistance = distance(footerDistance, bottom);
        this.lineNumbers = Math.max(0, Math.min(100, lineNumbers));
        this.verticalAlign = verticalAlign < VALIGN_TOP || verticalAlign > VALIGN_BOTTOM ? VALIGN_TOP : verticalAlign;
    }

    /// The body text starts under the top margin, as it normally does.
    public static final int VALIGN_TOP = 0;

    /// The body text is centred between the top and bottom margins.
    public static final int VALIGN_CENTER = 1;

    /// The body text ends on the bottom margin.
    public static final int VALIGN_BOTTOM = 2;

    /// Where the body text sits on a page it does not fill: `VALIGN_TOP`, `VALIGN_CENTER` or
    /// `VALIGN_BOTTOM`.
    public final int verticalAlign;

    /// A copy with the body text aligned vertically on the page, as a title page often is.
    ///
    /// #### Parameters
    ///
    /// - `align`: `VALIGN_TOP`, `VALIGN_CENTER` or `VALIGN_BOTTOM`; anything else is top
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withVerticalAlign(int align) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance,
                lineNumbers, align, linesPerPage, charsPerLine, textFlags));
    }

    // a distance that is not a number, negative or the default itself is automatic, so a file
    // that writes the default reads back equal to one that never named it
    private static float distance(float d, float margin) {
        if (!ok(d) || Math.round(d * 20) == Math.round(Math.min(36, margin * 0.5f) * 20)) {
            return -1;
        }
        return Math.min(d, 720);
    }

    /// The distance from the paper's top edge to the header, in points; -1 for automatic (half
    /// the top margin, at most half an inch).
    public final float headerDistance;

    /// The distance from the paper's bottom edge to the footer, in points; -1 for automatic.
    public final float footerDistance;

    /// Every how many lines the body's lines are numbered in the left margin; 0 for none.
    public final int lineNumbers;

    /// Text flag: words are hyphenated automatically at the end of a line.
    public static final int HYPHENATE = 1;

    /// Text flag: full-width CJK punctuation is drawn at half its width.
    public static final int COMPRESS_PUNCTUATION = 2;

    /// Text flag: the section reads right to left. Its columns run from the right edge and its
    /// paragraphs and tables read right to left.
    public static final int RTL = 4;

    /// Text flag: the gutter is on the right edge of the page (`w:rtlGutter`), as it is for a
    /// book bound on the right.
    public static final int RTL_GUTTER = 8;

    /// The document grid: the lines on a page, 0 for no line grid. Every line then takes a
    /// whole number of grid pitches.
    public final int linesPerPage;

    /// The document grid: the characters on a line, 0 for none. East Asian characters then
    /// advance by the grid pitch.
    public final int charsPerLine;

    /// The text flags, a combination of `HYPHENATE`, `COMPRESS_PUNCTUATION`, `RTL` and
    /// `RTL_GUTTER`.
    public final int textFlags;

    /// A copy with a document grid.
    ///
    /// #### Parameters
    ///
    /// - `lines`: lines per page, 0 for none
    ///
    /// - `chars`: characters per line, 0 for none
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withGrid(int lines, int chars) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance,
                lineNumbers, verticalAlign, lines, chars, textFlags));
    }

    /// A copy with different text flags.
    ///
    /// #### Parameters
    ///
    /// - `flags`: a combination of `HYPHENATE` and `COMPRESS_PUNCTUATION`
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withTextFlags(int flags) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance,
                lineNumbers, verticalAlign, linesPerPage, charsPerLine, flags));
    }

    /// Whether a text flag is set.
    ///
    /// #### Parameters
    ///
    /// - `flag`: `HYPHENATE` or `COMPRESS_PUNCTUATION`
    ///
    /// #### Returns
    ///
    /// true when set
    public boolean has(int flag) {
        return (textFlags & flag) != 0;
    }

    /// Where the header starts, measured from the top edge.
    ///
    /// #### Returns
    ///
    /// the distance in points
    public float headerEdge() {
        return headerDistance < 0 ? Math.min(36, top * 0.5f) : headerDistance;
    }

    /// Where the footer ends, measured from the bottom edge.
    ///
    /// #### Returns
    ///
    /// the distance in points
    public float footerEdge() {
        return footerDistance < 0 ? Math.min(36, bottom * 0.5f) : footerDistance;
    }

    /// A copy with header and footer distances.
    ///
    /// #### Parameters
    ///
    /// - `header`: from the top edge to the header, in points; -1 for automatic
    ///
    /// - `footer`: from the bottom edge to the footer, in points; -1 for automatic
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withHeaderDistance(float header, float footer) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, header, footer, lineNumbers, verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// A copy that numbers the body's lines.
    ///
    /// #### Parameters
    ///
    /// - `countBy`: number every this many lines, 1 for every line; 0 for none
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withLineNumbers(int countBy) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance,
                countBy, verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// Page numbers as 1, 2, 3.
    public static final int NUMBER_DECIMAL = 0;

    /// Page numbers as i, ii, iii.
    public static final int NUMBER_LOWER_ROMAN = 1;

    /// Page numbers as I, II, III.
    public static final int NUMBER_UPPER_ROMAN = 2;

    /// Page numbers as a, b, c.
    public static final int NUMBER_LOWER_LETTER = 3;

    /// Page numbers as A, B, C.
    public static final int NUMBER_UPPER_LETTER = 4;

    /// The paper color as `0xRRGGBB`, or -1 for none (white paper).
    public final int pageColor;

    /// The width of the box drawn around the page, in points; 0 for none.
    public final float borderWidth;

    /// The color of the page border as `0xRRGGBB`.
    public final int borderColor;

    /// How page numbers are written, one of the `NUMBER_` constants.
    public final int numberFormat;

    /// The number the first page carries.
    public final int numberStart;

    // w:type and w:pgNumType as a Word source wrote them, set by the reader on the spec it
    // built; every with- copy leaves them null, so an edited section writes its own
    String typeXml;
    String pgNumTypeXml;
    /// The section's `w:formProt` as read, written back while the section is unedited.
    String formProtXml;

    /// Whether the Word section this page belongs to protects its form fields (`w:formProt`).
    /// A later section's protection reads as its `SectionBreak`'s; the first section has no
    /// break, so its protection is surfaced here, on the document's page.
    ///
    /// #### Returns
    ///
    /// true when the section was read with a `w:formProt` that is not turned off
    public boolean isFormProtected() {
        return DocxReader.formProtected(formProtXml);
    }
    /// The section's `w:paperSrc`, `w:noEndnote`, `w15:footnoteColumns` and `w:sectPrChange`
    /// as read; null on every with- copy, like the ones above.
    String paperSrcXml;
    String noEndnoteXml;
    String footnoteColumnsXml;
    String sectPrChangeXml;
    // w:pgBorders as read, every side with its own line, space and offset; null on every
    // with- copy, so a border set afresh is written from the model's one box
    String pgBordersXml;
    // w:cols with columns of unequal widths, as read; null on every with- copy too
    String colsXml;

    /// A copy with a paper color.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`, or -1 for none
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withPageColor(int color) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, color,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// A copy with a box around every page, drawn halfway into the margins.
    ///
    /// #### Parameters
    ///
    /// - `widthPoints`: the line width, 0 for none, at most 12
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withBorder(float widthPoints, int color) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                widthPoints, color, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// A copy with a page number format and starting number.
    ///
    /// #### Parameters
    ///
    /// - `format`: one of the `NUMBER_` constants
    ///
    /// - `start`: the number of the first page
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withNumbering(int format, int start) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, format, start, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// Writes a page number in this page's format.
    ///
    /// #### Parameters
    ///
    /// - `n`: the page number
    ///
    /// #### Returns
    ///
    /// the text
    public String formatNumber(int n) {
        switch (numberFormat) {
            case NUMBER_LOWER_ROMAN:
                return roman(n, "mdclxvi");
            case NUMBER_UPPER_ROMAN:
                return roman(n, "MDCLXVI");
            case NUMBER_LOWER_LETTER:
                return letters(n, 'a');
            case NUMBER_UPPER_LETTER:
                return letters(n, 'A');
            default:
                return String.valueOf(n);
        }
    }

    private static String roman(int n, String d) {
        if (n <= 0 || n >= 4000) {
            return String.valueOf(n);
        }
        int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        int[][] sym = {{0}, {2, 0}, {1}, {2, 1}, {2}, {4, 2}, {3}, {4, 3}, {4}, {6, 4}, {5}, {6, 5}, {6}};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            while (n >= v[i]) {
                for (int k = 0; k < sym[i].length; k++) {
                    b.append(d.charAt(sym[i][k]));
                }
                n -= v[i];
            }
        }
        return b.toString();
    }

    private static String letters(int n, char base) {
        if (n <= 0) {
            return String.valueOf(n);
        }
        // Word's scheme: a..z, then aa..zz, then aaa..
        char c = (char) (base + (n - 1) % 26);
        int times = (n - 1) / 26 + 1;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < times; i++) {
            b.append(c);
        }
        return b.toString();
    }

    /// The number of text columns, 1 to 12.
    public final int columns;

    /// The space between columns, in points.
    public final float columnGap;

    /// A copy with the text set in columns.
    ///
    /// #### Parameters
    ///
    /// - `count`: 1 to 12; fewer are used when the columns would be narrower than 36 points
    ///
    /// - `gap`: the space between columns, 0 to 144 points
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withColumns(int count, float gap) {
        return carry(new PageSpec(width, height, top, right, bottom, left, count, gap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// A copy with different margins and every other setting kept.
    ///
    /// #### Parameters
    ///
    /// - `top`: the top margin
    ///
    /// - `right`: the right margin
    ///
    /// - `bottom`: the bottom margin
    ///
    /// - `left`: the left margin
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withMargins(float top, float right, float bottom, float left) {
        return carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    /// A copy turned to the other orientation, margins rotating with the paper.
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec rotated() {
        return carry(new PageSpec(height, width, left, top, right, bottom, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
    }

    private NoteNumbering footnotes;
    private NoteNumbering endnotes;

    private PageSpec carry(PageSpec p) {
        p.footnotes = footnotes;
        p.endnotes = endnotes;
        return p;
    }

    /// The section's footnote numbering, or null when it continues the section before (the
    /// first section then numbers as `NoteNumbering.FOOTNOTES`).
    ///
    /// #### Returns
    ///
    /// the rules or null
    public NoteNumbering footnoteNumbering() {
        return footnotes;
    }

    /// The section's endnote numbering, or null when it continues the section before.
    ///
    /// #### Returns
    ///
    /// the rules or null
    public NoteNumbering endnoteNumbering() {
        return endnotes;
    }

    /// A copy with its own note numbering.
    ///
    /// #### Parameters
    ///
    /// - `footnoteRules`: the footnote numbering, or null to continue the section before
    ///
    /// - `endnoteRules`: the endnote numbering, or null to continue the section before
    ///
    /// #### Returns
    ///
    /// the copy
    public PageSpec withNoteNumbering(NoteNumbering footnoteRules, NoteNumbering endnoteRules) {
        PageSpec p = carry(new PageSpec(width, height, top, right, bottom, left, columns, columnGap, pageColor,
                borderWidth, borderColor, numberFormat, numberStart, headerDistance, footerDistance, lineNumbers,
                verticalAlign, linesPerPage, charsPerLine, textFlags));
        p.footnotes = footnoteRules;
        p.endnotes = endnoteRules;
        return p;
    }

    /// The width of one column.
    ///
    /// #### Returns
    ///
    /// the width in points
    public float columnWidth() {
        return (contentWidth() - columnGap * (columns - 1)) / columns;
    }

    private static boolean ok(float x) {
        return !Float.isNaN(x) && !Float.isInfinite(x) && x >= 0;
    }

    /// The width between the margins.
    ///
    /// #### Returns
    ///
    /// the text width
    public float contentWidth() {
        return width - left - right;
    }

    /// The height between the margins.
    ///
    /// #### Returns
    ///
    /// the text height
    public float contentHeight() {
        return height - top - bottom;
    }

    /// Two pages are equal when their size and margins are.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof PageSpec)) {
            return false;
        }
        PageSpec p = (PageSpec) o;
        return Float.floatToIntBits(width) == Float.floatToIntBits(p.width)
                && Float.floatToIntBits(height) == Float.floatToIntBits(p.height)
                && Float.floatToIntBits(top) == Float.floatToIntBits(p.top)
                && Float.floatToIntBits(right) == Float.floatToIntBits(p.right)
                && Float.floatToIntBits(bottom) == Float.floatToIntBits(p.bottom)
                && Float.floatToIntBits(left) == Float.floatToIntBits(p.left)
                && columns == p.columns
                && Float.floatToIntBits(columnGap) == Float.floatToIntBits(p.columnGap)
                && pageColor == p.pageColor && borderColor == p.borderColor
                && Float.floatToIntBits(borderWidth) == Float.floatToIntBits(p.borderWidth)
                && numberFormat == p.numberFormat && numberStart == p.numberStart
                && Float.floatToIntBits(headerDistance) == Float.floatToIntBits(p.headerDistance)
                && Float.floatToIntBits(footerDistance) == Float.floatToIntBits(p.footerDistance)
                && lineNumbers == p.lineNumbers && verticalAlign == p.verticalAlign
                && linesPerPage == p.linesPerPage && charsPerLine == p.charsPerLine
                && textFlags == p.textFlags && same(footnotes, p.footnotes) && same(endnotes, p.endnotes);
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return Float.floatToIntBits(width) * 31 + Float.floatToIntBits(height);
    }
}
