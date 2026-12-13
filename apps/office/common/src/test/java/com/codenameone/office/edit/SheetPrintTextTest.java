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
package com.codenameone.office.edit;

import com.codename1.pdf.ui.PdfViewer;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetPdfExport;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// A printed sheet's text, rendered by the PDF reader on the real port, is
/// as wide as the font the PDF set it in. The sheet uses the standard
/// Helvetica, which has no outlines, so the reader draws each glyph in a
/// platform font at the glyph's position; that font set too large made
/// every glyph wider than its advance and the run smeared into itself.
/// Drawn at half scale, as the print preview draws it: 5px text.
@CodenameOneTest
public class SheetPrintTextTest {
    @Test
    public void smallTextIsAsMuchInkAsLargeTextScaledDown() throws Exception {
        Workbook book = new Workbook();
        Sheet sh = book.addSheet("S");
        sh.setColumnWidth(0, 300);
        sh.setCellValue(0, 0, "Regional revenue");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SheetPdfExport.toPdf(book, new SheetPdfExport.Options().gridlines(false)).save(out);
        byte[] pdf = out.toByteArray();
        // Ink grows with the square of the scale when every glyph is drawn
        // at its size. At 4x the platform font is honoured as asked, so it
        // calibrates what the half-scale preview should carry.
        double small = ink(pdf, 0.5);
        double large = ink(pdf, 2);
        double ratio = small * 16 / large;
        assertTrue(large > 0, "the text is drawn");
        assertTrue(ratio > 0.6 && ratio < 1.5, "half-scale text carries " + ratio
                + " times the ink of the large text scaled down");
    }

    // the darkness of a rendered page 1, summed over its pixels
    private static double ink(final byte[] pdf, final double scale) throws Exception {
        final int[][] px = new int[1][];
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                px[0] = new PdfViewer(pdf).renderPage(0, scale).getRGB();
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
        double sum = 0;
        for (int p : px[0]) {
            sum += 765 - (((p >> 16) & 0xff) + ((p >> 8) & 0xff) + (p & 0xff));
        }
        return sum;
    }
}
