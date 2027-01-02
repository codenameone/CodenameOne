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
package com.codename1.spreadsheet;

import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfPageSize;
import com.codename1.wordprocessing.PdfMeasurer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/// Prints a workbook to PDF, as a spreadsheet prints: each sheet's used cells cut into pages
/// down and then across, with the cells' looks, the column widths and row heights, merged
/// cells and, when the sheet shows them, its grid lines. Hidden rows and columns are left out.
///
/// ```java
/// Workbook workbook = new Workbook();
/// workbook.addSheet("Sheet1").setCellValue("A1", "Total");
/// PdfDocument pdf = SheetPdfExport.toPdf(workbook);
/// ByteArrayOutputStream out = new ByteArrayOutputStream();
/// pdf.save(out);
/// ```
public final class SheetPdfExport {
    private static final float MARGIN = 36;
    // less than a point of a cell on each page would make a page of nearly nothing, and many
    private static final float MIN_ROOM = 1;
    private static final float POINTS_PER_CHARACTER = 5.25f;
    private static final float DEFAULT_COLUMN = 48;
    private static final float DEFAULT_ROW = 15;
    private static final float PAD = 2;
    private static final int GRID = 0xd0d0d0;
    private static final float HEADING_WIDTH = 30;
    private static final int HEADING_FILL = 0xf0f0f0;
    private static final int HEADING_TEXT = 0x505050;

    private SheetPdfExport() {
    }

    /// The workbook as a PDF document on A4 pages.
    ///
    /// #### Parameters
    ///
    /// - `book`: the workbook
    ///
    /// #### Returns
    ///
    /// the document, with at least one page
    public static PdfDocument toPdf(Workbook book) {
        return toPdf(book, PdfPageSize.A4);
    }

    /// The workbook as a PDF document.
    ///
    /// #### Parameters
    ///
    /// - `book`: the workbook
    /// - `size`: the page size
    ///
    /// #### Returns
    ///
    /// the document, with at least one page
    public static PdfDocument toPdf(Workbook book, PdfPageSize size) {
        return toPdf(book, new Options().size(size));
    }

    /// Lays the workbook out for print with `o`: one sheet or every one, a print area,
    /// gridlines and row and column headings, and a scale that fits so many pages wide
    /// and tall. Everything stays vector.
    ///
    /// #### Parameters
    ///
    /// - `book`: the workbook
    /// - `o`: the options
    ///
    /// #### Returns
    ///
    /// the PDF, at least one page
    public static PdfDocument toPdf(Workbook book, Options o) {
        float room = 2 * MARGIN + MIN_ROOM;
        if (o.size.getWidth() < room + (o.headings ? HEADING_WIDTH : 0)
                || o.size.getHeight() < room + (o.headings ? DEFAULT_ROW : 0)) {
            throw new IllegalArgumentException("No room for cells on a page of " + o.size.getWidth() + " by "
                    + o.size.getHeight() + " points: " + MARGIN + " on each side are its margin");
        }
        PdfDocument pdf = new PdfDocument();
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (o.sheet < 0 || o.sheet == i) {
                sheet(pdf, book.getSheet(i), o);
            }
        }
        if (pdf.getPageCount() == 0) {
            pdf.addPage(o.size);
        }
        return pdf;
    }

    /// What `toPdf(Workbook, Options)` prints and how. The defaults print every sheet's
    /// used range on A4 at full size, with gridlines as each sheet shows them.
    public static final class Options {
        PdfPageSize size = PdfPageSize.A4;
        int sheet = -1;
        int[] area;
        Boolean gridlines;
        boolean headings;
        int pagesWide;
        int pagesTall;

        /// The paper, already turned for landscape when that is wanted.
        ///
        /// #### Parameters
        ///
        /// - `size`: the page size. Writing throws `IllegalArgumentException` for one with no room
        ///   left between the margins, half an inch on each side, and beside the headings
        ///
        /// #### Returns
        ///
        /// these options
        public Options size(PdfPageSize size) {
            this.size = size;
            return this;
        }

        /// Prints only sheet `index`; -1 prints every sheet.
        ///
        /// #### Parameters
        ///
        /// - `index`: the sheet, from zero
        ///
        /// #### Returns
        ///
        /// these options
        public Options sheet(int index) {
            this.sheet = index;
            return this;
        }

        /// Prints only the cells from `(firstRow, firstColumn)` to `(lastRow, lastColumn)`,
        /// inclusive and from zero, instead of the used range.
        ///
        /// #### Parameters
        ///
        /// - `firstRow`: the top row
        /// - `firstColumn`: the left column
        /// - `lastRow`: the bottom row
        /// - `lastColumn`: the right column
        ///
        /// #### Returns
        ///
        /// these options
        public Options printArea(int firstRow, int firstColumn, int lastRow, int lastColumn) {
            this.area = new int[]{Math.min(firstRow, lastRow), Math.min(firstColumn, lastColumn),
                Math.max(firstRow, lastRow), Math.max(firstColumn, lastColumn)};
            return this;
        }

        /// Prints the gridlines or leaves them out, whatever the sheet shows.
        ///
        /// #### Parameters
        ///
        /// - `print`: true for gridlines
        ///
        /// #### Returns
        ///
        /// these options
        public Options gridlines(boolean print) {
            this.gridlines = print ? Boolean.TRUE : Boolean.FALSE;
            return this;
        }

        /// Prints column letters above and row numbers beside the cells on every page.
        ///
        /// #### Parameters
        ///
        /// - `print`: true for headings
        ///
        /// #### Returns
        ///
        /// these options
        public Options headings(boolean print) {
            this.headings = print;
            return this;
        }

        /// Shrinks each sheet until it is at most `wide` pages across and `tall` pages
        /// down; 0 leaves that direction free. Nothing is enlarged.
        ///
        /// #### Parameters
        ///
        /// - `wide`: pages across, or 0
        /// - `tall`: pages down, or 0
        ///
        /// #### Returns
        ///
        /// these options
        public Options fitTo(int wide, int tall) {
            this.pagesWide = Math.max(0, wide);
            this.pagesTall = Math.max(0, tall);
            return this;
        }
    }

    static float columnPoints(Sheet s, int c) {
        double w = s.getColumnWidth(c);
        return w > 0 ? (float) (w * POINTS_PER_CHARACTER) : DEFAULT_COLUMN;
    }

    static float rowPoints(Sheet s, int r) {
        double h = s.getRowHeight(r);
        if (h > 0) {
            return (float) h;
        }
        // a row with no height of its own is as tall as its wrapped cells need
        float tall = DEFAULT_ROW;
        Cell[] cells = s.rowCells(r);
        for (int c = 0; cells != null && c < cells.length; c++) {
            CellStyle st = cells[c] == null ? CellStyle.DEFAULT : s.getCellStyle(r, c);
            if (st.isWrap() && st.getRotation() == 0 && !s.isColumnHidden(c) && s.findMergedRegion(r, c) < 0) {
                // measured in the font it is drawn in, which a conditional format may make bold
                st = s.getEffectiveCellStyle(r, c);
                PdfFont f = font(st);
                float pt = points(st);
                int n = lines(s.getCellText(r, c), true, f, pt, columnPoints(s, c) - 2 * PAD).size();
                tall = Math.max(tall, n * f.getLineHeight(pt) + 2 * PAD);
            }
        }
        return tall;
    }

    // where each row or column of [from, to) starts, in points from the first, and the end of the
    // last; a hidden one takes no room
    private static double[] places(Sheet s, int from, int to, boolean rows) {
        double[] out = new double[to - from + 1];
        for (int i = from; i < to; i++) {
            boolean hidden = rows ? s.isRowHidden(i) : s.isColumnHidden(i);
            out[i - from + 1] = out[i - from] + (hidden ? 0 : rows ? rowPoints(s, i) : columnPoints(s, i));
        }
        return out;
    }

    // runs of shown indexes, each fitting `room` points; a row or column larger than that is a run
    // of its own for each page it takes, the third element saying which of them it is
    private static List<int[]> pages(double[] at, int from, double room) {
        List<int[]> out = new ArrayList<int[]>();
        int start = -1;
        int n = at.length - 1;
        for (int i = 0; i < n; i++) {
            if (at[i + 1] <= at[i]) {
                continue;
            }
            if (start >= 0 && at[i + 1] - at[start] > room) {
                out.add(new int[]{from + start, from + i, 0});
                start = -1;
            }
            if (at[i + 1] - at[i] > room) {
                for (int part = 0; at[i] + part * room < at[i + 1] - 0.02; part++) {
                    out.add(new int[]{from + i, from + i + 1, part});
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (start >= 0) {
            out.add(new int[]{from + start, from + n, 0});
        }
        return out;
    }

    // `scale`, or less where the rows or columns take more than `most` pages of `room` points
    // with `head` of them for a heading: no row or column that fits a page is cut, so one is seldom full
    private static float fit(float scale, double[] at, int most, float room, float head) {
        float fitted = scale;
        for (int i = 0; most > 0 && i < 1000 && pages(at, 0, room / fitted - head + 0.01f).size() > most; i++) {
            fitted *= 0.99f;
        }
        return fitted;
    }

    private static void sheet(PdfDocument pdf, Sheet s, Options o) {
        int r0 = 0;
        int c0 = 0;
        int rows = s.getUsedRowCount();
        int cols = s.getUsedColumnCount();
        if (o.area != null) {
            r0 = o.area[0];
            c0 = o.area[1];
            rows = o.area[2] + 1;
            cols = o.area[3] + 1;
        }
        if (rows <= r0 || cols <= c0) {
            return;
        }
        float headW = o.headings ? HEADING_WIDTH : 0;
        float headH = o.headings ? DEFAULT_ROW : 0;
        float w = o.size.getWidth() - 2 * MARGIN;
        float h = o.size.getHeight() - 2 * MARGIN;
        double[] xs = places(s, c0, cols, false);
        double[] ys = places(s, r0, rows, true);
        float scale = 1;
        if (o.pagesWide > 0) {
            scale = Math.min(scale, o.pagesWide * w / (float) (xs[xs.length - 1] + o.pagesWide * headW));
        }
        if (o.pagesTall > 0) {
            scale = Math.min(scale, o.pagesTall * h / (float) (ys[ys.length - 1] + o.pagesTall * headH));
        }
        scale = fit(fit(scale, xs, o.pagesWide, w, headW), ys, o.pagesTall, h, headH);
        // the room a page has for cells, in unscaled points; a hair over for rounding
        float roomW = w / scale - headW + 0.01f;
        float roomH = h / scale - headH + 0.01f;
        boolean grid = o.gridlines != null ? o.gridlines.booleanValue() : s.isGridLinesShown();
        List<int[]> across = pages(xs, c0, roomW);
        List<int[]> down = pages(ys, r0, roomH);
        for (int[] cr : across) {
            for (int[] rr : down) {
                PdfCanvas c = pdf.addPage(o.size).getCanvas();
                c.save();
                c.translate(MARGIN, MARGIN);
                c.scale(scale, scale);
                // how much of a row or column larger than a page the pages before showed
                float pastX = cr[2] * roomW;
                float pastY = rr[2] * roomH;
                if (o.headings) {
                    headings(c, s, rr, cr, headW, headH, new float[] {pastX, pastY, roomW, roomH});
                }
                c.translate(headW, headH);
                if (xs[cr[1] - c0] - xs[cr[0] - c0] > roomW || ys[rr[1] - r0] - ys[rr[0] - r0] > roomH) {
                    // half a line more, for the borders along the edge
                    c.rect(-0.25f, -0.25f, roomW + 0.5f, roomH + 0.5f).clip();
                    c.translate(-pastX, -pastY);
                }
                page(c, s, rr, cr, grid, new int[] {r0, c0}, ys, xs);
                c.restore();
            }
        }
    }

    // the column letters across the top and the row numbers down the side
    // `view` is where the page starts in its first row and column and what room it has, and a
    // heading is over what the page shows
    private static void headings(PdfCanvas c, Sheet s, int[] rr, int[] cr, float headW, float headH, float[] view) {
        PdfFont f = PdfFont.HELVETICA;
        float pt = 8;
        c.setLineWidth(0.5f).setStrokeColor(GRID);
        float x = headW;
        for (int col = cr[0]; col < cr[1]; col++) {
            if (s.isColumnHidden(col)) {
                continue;
            }
            float cw = Math.min(columnPoints(s, col) - view[0], view[2]);
            c.setFillColor(HEADING_FILL).fillRect(x, 0, cw, headH);
            c.strokeRect(x, 0, cw, headH);
            String t = SheetTable.columnLetters(col);
            c.setFillColor(HEADING_TEXT).setFont(f, pt)
                    .drawText(t, x + (cw - f.getStringWidth(t, pt)) / 2, (headH + f.getAscent(pt)) / 2);
            x += cw;
        }
        float y = headH;
        for (int r = rr[0]; r < rr[1]; r++) {
            if (s.isRowHidden(r)) {
                continue;
            }
            float rh = Math.min(rowPoints(s, r) - view[1], view[3]);
            c.setFillColor(HEADING_FILL).fillRect(0, y, headW, rh);
            c.strokeRect(0, y, headW, rh);
            String t = String.valueOf(r + 1);
            c.setFillColor(HEADING_TEXT).setFont(f, pt)
                    .drawText(t, (headW - f.getStringWidth(t, pt)) / 2, y + (rh + f.getAscent(pt)) / 2);
            y += rh;
        }
    }

    private static void page(PdfCanvas c, Sheet s, int[] rr, int[] cr, boolean grid, int[] origin, double[] ys,
            double[] xs) {
        HashSet<Integer> drawn = new HashSet<Integer>();
        double top = ys[rr[0] - origin[0]];
        double left = xs[cr[0] - origin[1]];
        for (int r = rr[0]; r < rr[1]; r++) {
            if (s.isRowHidden(r)) {
                continue;
            }
            float y = (float) (ys[r - origin[0]] - top);
            float rh = (float) (ys[r - origin[0] + 1] - ys[r - origin[0]]);
            for (int col = cr[0]; col < cr[1]; col++) {
                if (s.isColumnHidden(col)) {
                    continue;
                }
                float x = (float) (xs[col - origin[1]] - left);
                float cw = (float) (xs[col - origin[1] + 1] - xs[col - origin[1]]);
                int m = s.findMergedRegion(r, col);
                if (m < 0) {
                    cell(c, s, r, col, x, y, cw, rh, grid);
                } else if (drawn.add(Integer.valueOf(m))) {
                    // the whole merged cell, of which the page shows its own part: one that runs
                    // over several pages has its text, fill and borders where it has them, once
                    int[] g = s.getMergedRegion(m);
                    int r1 = Math.max(g[0], origin[0]) - origin[0];
                    int c1 = Math.max(g[1], origin[1]) - origin[1];
                    int r2 = Math.min(g[2] - origin[0] + 1, ys.length - 1);
                    int c2 = Math.min(g[3] - origin[1] + 1, xs.length - 1);
                    boolean parted = g[0] < rr[0] || g[1] < cr[0] || g[2] >= rr[1] || g[3] >= cr[1];
                    if (parted) {
                        c.save();
                        // half a line more, for the borders along the edge
                        c.rect(-0.25f, -0.25f, (float) (xs[cr[1] - origin[1]] - left) + 0.5f,
                                (float) (ys[rr[1] - origin[0]] - top) + 0.5f).clip();
                    }
                    cell(c, s, g[0], g[1], (float) (xs[c1] - left), (float) (ys[r1] - top),
                            (float) (xs[c2] - xs[c1]), (float) (ys[r2] - ys[r1]), grid);
                    if (parted) {
                        c.restore();
                    }
                }
            }
        }
    }

    private static PdfFont font(CellStyle st) {
        if (st.isBold()) {
            return st.isItalic() ? PdfFont.HELVETICA_BOLD_OBLIQUE : PdfFont.HELVETICA_BOLD;
        }
        return st.isItalic() ? PdfFont.HELVETICA_OBLIQUE : PdfFont.HELVETICA;
    }

    // "general" as Excel resolves it: numbers right, text by its reading direction, so a
    // Hebrew or Arabic string (its first strong character right to left) aligns right
    static int generalAlignment(Object value, String text) {
        return !(value instanceof String) || com.codename1.util.Bidi.direction(text) == com.codename1.util.Bidi.RTL
                ? CellStyle.ALIGN_RIGHT : CellStyle.ALIGN_LEFT;
    }

    private static void cell(PdfCanvas c, Sheet s, int r, int col, float x, float y, float w, float h,
            boolean grid) {
        CellStyle st = s.getEffectiveCellStyle(r, col);
        if (st.getFillColor() != CellStyle.NO_COLOR) {
            c.setFillColor(st.getFillColor()).fillRect(x, y, w, h);
        }
        c.setLineWidth(0.5f);
        if (grid) {
            c.setStrokeColor(GRID).strokeRect(x, y, w, h);
        }
        int b = st.getBorders();
        if (b != 0) {
            c.setStrokeColor(0);
            if ((b & CellStyle.BORDER_TOP) != 0) {
                c.drawLine(x, y, x + w, y);
            }
            if ((b & CellStyle.BORDER_BOTTOM) != 0) {
                c.drawLine(x, y + h, x + w, y + h);
            }
            if ((b & CellStyle.BORDER_LEFT) != 0) {
                c.drawLine(x, y, x, y + h);
            }
            if ((b & CellStyle.BORDER_RIGHT) != 0) {
                c.drawLine(x + w, y, x + w, y + h);
            }
        }
        String text = s.getCellText(r, col);
        if (text.length() == 0) {
            return;
        }
        PdfFont f = font(st);
        float pt = points(st);
        int align = st.getAlignment();
        if (align == CellStyle.ALIGN_GENERAL) {
            align = generalAlignment(s.getCellValue(r, col), text);
        }
        c.save();
        c.rect(x, y, w, h).clip();
        // the colour the number format names, the red of a negative, over the font's
        int color = s.formatColor(r, col);
        if (color < 0) {
            color = st.getTextColor() == CellStyle.NO_COLOR ? 0 : st.getTextColor();
        }
        c.setFillColor(color).setStrokeColor(color);
        int turn = st.getRotation();
        if (turn == 0) {
            lines(c, st, f, pt, lines(text, st.isWrap(), f, pt, w - 2 * PAD), align, x, y, w, h);
        } else if (turn == CellStyle.ROTATION_STACKED) {
            lines(c, st, f, pt, Values.letters(text), CellStyle.ALIGN_CENTER, x, y, w, h);
        } else {
            // turned about the middle of the cell, which is where the grid turns it
            c.translate(x + w / 2, y + h / 2).rotate(-Math.toRadians(turn));
            float tw = PdfMeasurer.stringWidth(f, pt, text);
            List<String> one = new ArrayList<String>();
            one.add(text);
            lines(c, st, f, pt, one, CellStyle.ALIGN_CENTER, -tw / 2, -pt, tw, 2 * pt);
        }
        c.restore();
    }

    private static float points(CellStyle st) {
        return st.getFontSize() > 0 ? st.getFontSize() : 10;
    }

    // draws lines of text in a cell's box, one under the other
    private static void lines(PdfCanvas c, CellStyle st, PdfFont f, float pt, List<String> lines, int align,
            float x, float y, float w, float h) {
        float step = f.getLineHeight(pt);
        float all = step * (lines.size() - 1);
        // the bottom is where text is by default, which in a row of one line reads better centred
        int v = lines.size() == 1 && h <= 2 * step && st.getVerticalAlignment() != CellStyle.VALIGN_TOP
                ? CellStyle.VALIGN_MIDDLE : st.getVerticalAlignment();
        float ascent = f.getAscent(pt);
        float descent = Math.abs(f.getDescent(pt));
        // text sits on its baseline: centred by its ascent and descent
        float ty = v == CellStyle.VALIGN_TOP ? y + PAD + ascent
                : v == CellStyle.VALIGN_MIDDLE ? y + (h - all + ascent - descent) / 2 : y + h - PAD - descent - all;
        for (String line : lines) {
            float tw = PdfMeasurer.stringWidth(f, pt, line);
            float tx = align == CellStyle.ALIGN_RIGHT ? x + w - PAD - tw
                    : align == CellStyle.ALIGN_CENTER ? x + (w - tw) / 2 : x + PAD;
            PdfMeasurer.drawText(c, f, pt, line, tx, ty);
            c.setLineWidth(Math.max(0.5f, pt / 16));
            if (st.isUnderline()) {
                c.drawLine(tx, ty + pt / 8, tx + tw, ty + pt / 8);
            }
            if (st.isStrikethrough()) {
                c.drawLine(tx, ty - ascent / 3, tx + tw, ty - ascent / 3);
            }
            ty += step;
        }
    }

    // the lines a cell's text is set in: cut at its line breaks and, where it wraps, between
    // words once a line is full; a word longer than a line is cut where it ends
    static List<String> lines(String text, boolean wrap, PdfFont f, float pt, float room) {
        List<String> out = new ArrayList<String>();
        if (!wrap) {
            // one line, as a cell that does not wrap shows its line breaks as spaces
            out.add(text.replace('\n', ' '));
            return out;
        }
        int start = 0;
        while (start <= text.length()) {
            int stop = text.indexOf('\n', start);
            stop = stop < 0 ? text.length() : stop;
            int from = start;
            int fits = start;
            int i = start;
            while (i < stop) {
                int word = i;
                while (word < stop && text.charAt(word) == ' ') {
                    word++;
                }
                while (word < stop && text.charAt(word) != ' ') {
                    word++;
                }
                if (PdfMeasurer.stringWidth(f, pt, text.substring(from, word)) <= room) {
                    fits = word;
                    i = word;
                } else if (fits > from) {
                    out.add(text.substring(from, fits));
                    from = fits;
                    while (from < stop && text.charAt(from) == ' ') {
                        from++;
                    }
                    fits = from;
                    i = from;
                } else {
                    int cut = from + 1;
                    while (cut < word && (Character.isLowSurrogate(text.charAt(cut))
                            || PdfMeasurer.stringWidth(f, pt, text.substring(from, cut + 1)) <= room)) {
                        cut++;
                    }
                    out.add(text.substring(from, cut));
                    from = cut;
                    fits = from;
                    i = from;
                }
            }
            if (from < stop || from == start) {
                out.add(text.substring(from, stop));
            }
            start = stop + 1;
        }
        return out;
    }
}
