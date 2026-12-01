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
import com.codename1.pdf.PdfPage;
import com.codename1.pdf.PdfPageSize;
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
        PdfDocument pdf = new PdfDocument();
        for (int i = 0; i < book.getSheetCount(); i++) {
            sheet(pdf, book.getSheet(i), size);
        }
        if (pdf.getPageCount() == 0) {
            pdf.addPage(size);
        }
        return pdf;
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
    private static List<int[]> pages(Sheet s, int n, boolean rows, float room) {
        List<int[]> out = new ArrayList<int[]>();
        int start = -1;
        float used = 0;
        for (int i = 0; i < n; i++) {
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

    private static void sheet(PdfDocument pdf, Sheet s, PdfPageSize size) {
        int rows = s.getUsedRowCount();
        int cols = s.getUsedColumnCount();
        if (rows == 0 || cols == 0) {
            return;
        }
        float w = size.getWidth() - 2 * MARGIN;
        float h = size.getHeight() - 2 * MARGIN;
        List<int[]> across = pages(s, cols, false, w);
        List<int[]> down = pages(s, rows, true, h);
        for (int[] cr : across) {
            for (int[] rr : down) {
                PdfPage page = pdf.addPage(size);
                page(page.getCanvas(), s, rr, cr);
            }
        }
    }

    private static void page(PdfCanvas c, Sheet s, int[] rr, int[] cr) {
        float y = MARGIN;
        for (int r = rr[0]; r < rr[1]; r++) {
            if (s.isRowHidden(r)) {
                continue;
            }
            float rh = rowPoints(s, r);
            float x = MARGIN;
            for (int col = cr[0]; col < cr[1]; col++) {
                if (s.isColumnHidden(col)) {
                    continue;
                }
                float cw = columnPoints(s, col);
                int m = s.findMergedRegion(r, col);
                if (m < 0) {
                    cell(c, s, r, col, x, y, cw, rh);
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
                        cell(c, s, r, col, x, y, mw, mh);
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

    private static void cell(PdfCanvas c, Sheet s, int r, int col, float x, float y, float w, float h) {
        CellStyle st = s.getCellStyle(r, col);
        if (st.getFillColor() != CellStyle.NO_COLOR) {
            c.setFillColor(st.getFillColor()).fillRect(x, y, w, h);
        }
        c.setLineWidth(0.5f);
        if (s.isGridLinesShown()) {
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
        float tw = f.getStringWidth(text, pt);
        int align = st.getAlignment();
        if (align == CellStyle.ALIGN_GENERAL) {
            align = s.getCellValue(r, col) instanceof String ? CellStyle.ALIGN_LEFT : CellStyle.ALIGN_RIGHT;
        }
        float tx = align == CellStyle.ALIGN_RIGHT ? x + w - PAD - tw
                : align == CellStyle.ALIGN_CENTER ? x + (w - tw) / 2 : x + PAD;
        // text sits on its baseline: centred by its ascent and descent
        float ty = y + (h + f.getAscent(pt) - Math.abs(f.getDescent(pt))) / 2;
        c.save();
        c.rect(x, y, w, h).clip();
        c.setFillColor(st.getTextColor() == CellStyle.NO_COLOR ? 0 : st.getTextColor());
        c.setFont(f, pt).drawText(text, tx, ty);
        c.restore();
    }
}
