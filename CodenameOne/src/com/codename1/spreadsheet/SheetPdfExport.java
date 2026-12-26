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
        /// - `size`: the page size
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
        return h > 0 ? (float) h : DEFAULT_ROW;
    }

    // runs of shown indexes, each fitting `room` points
    private static List<int[]> pages(Sheet s, int from, int n, boolean rows, float room) {
        List<int[]> out = new ArrayList<int[]>();
        int start = -1;
        float used = 0;
        for (int i = from; i < n; i++) {
            if (rows ? s.isRowHidden(i) : s.isColumnHidden(i)) {
                continue;
            }
            float size = rows ? rowPoints(s, i) : columnPoints(s, i);
            if (start >= 0 && used + size > room) {
                out.add(new int[]{start, i});
                start = -1;
            }
            if (start < 0) {
                start = i;
                used = 0;
            }
            used += size;
        }
        if (start >= 0) {
            out.add(new int[]{start, n});
        }
        return out;
    }

    // the shown extent of [from, to) in points
    private static float extent(Sheet s, int from, int to, boolean rows) {
        float t = 0;
        for (int i = from; i < to; i++) {
            if (!(rows ? s.isRowHidden(i) : s.isColumnHidden(i))) {
                t += rows ? rowPoints(s, i) : columnPoints(s, i);
            }
        }
        return t;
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
        float scale = 1;
        if (o.pagesWide > 0) {
            scale = Math.min(scale, o.pagesWide * w / (extent(s, c0, cols, false) + o.pagesWide * headW));
        }
        if (o.pagesTall > 0) {
            scale = Math.min(scale, o.pagesTall * h / (extent(s, r0, rows, true) + o.pagesTall * headH));
        }
        // the room a page has for cells, in unscaled points; a hair over for rounding
        float roomW = w / scale - headW + 0.01f;
        float roomH = h / scale - headH + 0.01f;
        boolean grid = o.gridlines != null ? o.gridlines.booleanValue() : s.isGridLinesShown();
        List<int[]> across = pages(s, c0, cols, false, roomW);
        List<int[]> down = pages(s, r0, rows, true, roomH);
        for (int[] cr : across) {
            for (int[] rr : down) {
                PdfCanvas c = pdf.addPage(o.size).getCanvas();
                c.save();
                c.translate(MARGIN, MARGIN);
                c.scale(scale, scale);
                if (o.headings) {
                    headings(c, s, rr, cr, headW, headH);
                }
                c.translate(headW, headH);
                page(c, s, rr, cr, grid);
                c.restore();
            }
        }
    }

    // the column letters across the top and the row numbers down the side
    private static void headings(PdfCanvas c, Sheet s, int[] rr, int[] cr, float headW, float headH) {
        PdfFont f = PdfFont.HELVETICA;
        float pt = 8;
        c.setLineWidth(0.5f).setStrokeColor(GRID);
        float x = headW;
        for (int col = cr[0]; col < cr[1]; col++) {
            if (s.isColumnHidden(col)) {
                continue;
            }
            float cw = columnPoints(s, col);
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
            float rh = rowPoints(s, r);
            c.setFillColor(HEADING_FILL).fillRect(0, y, headW, rh);
            c.strokeRect(0, y, headW, rh);
            String t = String.valueOf(r + 1);
            c.setFillColor(HEADING_TEXT).setFont(f, pt)
                    .drawText(t, (headW - f.getStringWidth(t, pt)) / 2, y + (rh + f.getAscent(pt)) / 2);
            y += rh;
        }
    }

    private static void page(PdfCanvas c, Sheet s, int[] rr, int[] cr, boolean grid) {
        float y = 0;
        for (int r = rr[0]; r < rr[1]; r++) {
            if (s.isRowHidden(r)) {
                continue;
            }
            float rh = rowPoints(s, r);
            float x = 0;
            for (int col = cr[0]; col < cr[1]; col++) {
                if (s.isColumnHidden(col)) {
                    continue;
                }
                float cw = columnPoints(s, col);
                int m = s.findMergedRegion(r, col);
                if (m < 0) {
                    cell(c, s, r, col, x, y, cw, rh, grid);
                } else {
                    int[] g = s.getMergedRegion(m);
                    if (g[0] == r && g[1] == col) {
                        float mw = 0;
                        for (int k = col; k <= g[3] && k < cr[1]; k++) {
                            mw += s.isColumnHidden(k) ? 0 : columnPoints(s, k);
                        }
                        float mh = 0;
                        for (int k = r; k <= g[2] && k < rr[1]; k++) {
                            mh += s.isRowHidden(k) ? 0 : rowPoints(s, k);
                        }
                        cell(c, s, r, col, x, y, mw, mh, grid);
                    }
                }
                x += cw;
            }
            y += rh;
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
        CellStyle st = s.getCellStyle(r, col);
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
        float pt = st.getFontSize() > 0 ? st.getFontSize() : 10;
        float tw = PdfMeasurer.stringWidth(f, pt, text);
        int align = st.getAlignment();
        if (align == CellStyle.ALIGN_GENERAL) {
            align = generalAlignment(s.getCellValue(r, col), text);
        }
        float tx = align == CellStyle.ALIGN_RIGHT ? x + w - PAD - tw
                : align == CellStyle.ALIGN_CENTER ? x + (w - tw) / 2 : x + PAD;
        // text sits on its baseline: centred by its ascent and descent
        float ty = y + (h + f.getAscent(pt) - Math.abs(f.getDescent(pt))) / 2;
        c.save();
        c.rect(x, y, w, h).clip();
        // the colour the number format names, the red of a negative, over the font's
        int color = s.formatColor(r, col);
        if (color < 0) {
            color = st.getTextColor() == CellStyle.NO_COLOR ? 0 : st.getTextColor();
        }
        c.setFillColor(color);
        PdfMeasurer.drawText(c, f, pt, text, tx, ty);
        c.restore();
    }
}
