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

import com.codename1.pdf.PdfDocument;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Printing a workbook: pages down and across, hidden columns left out.
class SheetPdfExportTest {
    @Test
    void generalAlignmentFollowsReadingDirection() {
        assertEquals(CellStyle.ALIGN_RIGHT, SheetPdfExport.generalAlignment("\u05e9\u05dc\u05d5\u05dd", "\u05e9\u05dc\u05d5\u05dd"));
        assertEquals(CellStyle.ALIGN_RIGHT, SheetPdfExport.generalAlignment("\u0645\u0631\u062d\u0628\u0627 1", "\u0645\u0631\u062d\u0628\u0627 1"));
        assertEquals(CellStyle.ALIGN_LEFT, SheetPdfExport.generalAlignment("Hello \u05e9", "Hello \u05e9"));
        assertEquals(CellStyle.ALIGN_RIGHT, SheetPdfExport.generalAlignment(Double.valueOf(4), "4"));
    }

    @Test
    void cutsIntoPages() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        for (int r = 0; r < 120; r++) {
            s.setCellValue(r, 0, "row " + r);
            s.setCellValue(r, 1, Double.valueOf(r));
        }
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withBold(true).withFillColor(0xffee00));
        s.addMergedRegion(1, 0, 1, 1);
        PdfDocument pdf = SheetPdfExport.toPdf(book);
        // 15pt rows on an A4 page with half-inch margins: 51 rows a page
        assertEquals(3, pdf.getPageCount());
        s.setColumnWidth(5, 200);
        s.setCellValue(0, 5, "wide");
        // the column is wider than a page: it goes on over three of them, and nothing is cut off
        assertEquals(12, SheetPdfExport.toPdf(book).getPageCount());
        s.setColumnHidden(5, true);
        assertEquals(3, SheetPdfExport.toPdf(book).getPageCount());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pdf.save(out);
        assertTrue(out.size() > 1000);
        assertEquals(1, SheetPdfExport.toPdf(new Workbook()).getPageCount());
    }
    // A negative under "0;[Red]-0" printed black: the colour of the format's section was left
    // to the screen. It prints red, and only the negative does.
    @Test
    void theNumberFormatsColourIsPrinted() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue(0, 0, Double.valueOf(42));
        s.setCellFormat(0, 0, "0;[Red]-0");
        assertFalse(content(book).contains("1 0 0 rg"), "a positive is not red");
        s.setCellValue(0, 0, Double.valueOf(-42));
        assertTrue(content(book).contains("1 0 0 rg"), "the negative is");
    }

    private static String content(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SheetPdfExport.toPdf(book).setCompress(false).save(out);
        return new String(out.toByteArray(), "ISO-8859-1");
    }
}
