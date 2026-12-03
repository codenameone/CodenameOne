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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Pictures floating over a sheet: undo, rows moving under them, and the trip through XLSX
/// and OpenDocument beside a chart.
class SheetPictureTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3, 4};
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 9, 8, 7};

    @Test
    void addingMovingAndUndo() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        final int[] told = {0};
        book.addChartListener(sheet -> told[0]++);
        SheetPicture p = new SheetPicture(PNG, null, 2, 1, 4, 3);
        assertEquals("image/png", p.getMime());
        s.addPicture(p);
        s.setPictures(Collections.singletonList(p.withPlace(5, 5, 2, 2).withName("Logo")));
        assertEquals(2, told[0]);
        h.undo();
        assertEquals(Collections.singletonList(p), s.getPictures());
        h.undo();
        assertTrue(s.getPictures().isEmpty());
        h.redo();
        assertEquals(p, s.getPictures().get(0));
        assertThrows(IllegalArgumentException.class, () -> new SheetPicture(new byte[0], null, 0, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SheetPicture(PNG, null, 0, 0, 0, 1));
        byte[] copy = p.getData();
        copy[0] = 0;
        assertArrayEquals(PNG, p.getData(), "the picture keeps its own bytes");
    }

    @Test
    void picturesFollowRowsAndColumnsAndUndoPutsThemBack() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addPicture(new SheetPicture(PNG, null, 4, 3, 2, 2));
        WorkbookHistory h = book.getHistory();
        s.insertRows(1, 3);
        assertEquals(7, s.getPictures().get(0).getRow());
        s.removeRows(6, 4);
        assertEquals(6, s.getPictures().get(0).getRow(), "a removed anchor lands after the removed rows");
        assertEquals(2, s.getPictures().get(0).getRows(), "and is never removed");
        s.insertColumns(0, 2);
        assertEquals(5, s.getPictures().get(0).getColumn());
        h.undo();
        h.undo();
        h.undo();
        assertEquals(4, s.getPictures().get(0).getRow());
        assertEquals(3, s.getPictures().get(0).getColumn());
    }

    private static Workbook sample() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Data 'one' x");
        s.setCellValue(0, 0, "a");
        s.setCellValue(1, 0, Double.valueOf(3));
        s.addChart(new SheetChart(SheetChart.COLUMN, 0, 0, 1, 0));
        s.addPicture(new SheetPicture(PNG, "image/png", 3, 2, 5, 4).withName("office-part:p7"));
        s.addPicture(new SheetPicture(JPEG, "image/jpeg", 40, 0, 1, 1));
        book.addSheet("Empty");
        book.addSheet("More").addPicture(new SheetPicture(PNG, null, 0, 0, 2, 2));
        return book;
    }

    private static Workbook trip(Workbook book, Workbook.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, f);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static void check(Workbook book, Workbook back) {
        for (int i = 0; i < book.getSheetCount(); i++) {
            List<SheetPicture> want = book.getSheet(i).getPictures();
            List<SheetPicture> got = back.getSheet(i).getPictures();
            assertEquals(want.size(), got.size(), "sheet " + i);
            for (int k = 0; k < want.size(); k++) {
                SheetPicture w = want.get(k);
                SheetPicture g = got.get(k);
                assertArrayEquals(w.getData(), g.getData());
                assertEquals(w.getMime(), g.getMime());
                assertEquals(Arrays.asList(w.getRow(), w.getColumn(), w.getRows(), w.getColumns()),
                        Arrays.asList(g.getRow(), g.getColumn(), g.getRows(), g.getColumns()));
            }
        }
        assertEquals("office-part:p7", back.getSheet(0).getPictures().get(0).getName());
    }

    @Test
    void xlsxKeepsTheSvgOriginalBesideTheRasterBlip() throws IOException {
        Workbook book = new Workbook();
        SheetPicture p = new SheetPicture(PNG, null, 1, 1, 2, 2);
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes("UTF-8");
        p.xlsxSvg = svg;
        book.addSheet("S").addPicture(p);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        java.util.Map<String, byte[]> parts = com.codename1.impl.office.ZipParts.read(
                new ByteArrayInputStream(out.toByteArray()), "test");
        assertArrayEquals(svg, parts.get("xl/media/image1.svg"));
        assertTrue(new String(parts.get("xl/drawings/drawing1.xml"), "UTF-8").indexOf("svgBlip") > 0);
        assertTrue(new String(parts.get("[Content_Types].xml"), "UTF-8").indexOf("image/svg+xml") > 0);
        SheetPicture back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX)
                .getSheet(0).getPictures().get(0);
        assertArrayEquals(PNG, back.getData());
        assertArrayEquals(svg, back.xlsxSvg);
        assertArrayEquals(svg, back.withPlace(3, 3, 1, 1).xlsxSvg, "a move keeps the original");
        assertEquals(null, back.withImage(JPEG, "image/jpeg").xlsxSvg, "another image is not that SVG");
    }

    @Test
    void xlsxKeepsPicturesBesideCharts() throws IOException {
        Workbook book = sample();
        Workbook back = trip(book, Workbook.Format.XLSX);
        check(book, back);
        assertEquals(book.getSheet(0).getCharts(), back.getSheet(0).getCharts(), "the chart shares the drawing");
    }

    @Test
    void openDocumentKeepsPictures() throws IOException {
        Workbook book = sample();
        Workbook back = trip(book, Workbook.Format.ODS);
        check(book, back);
        assertEquals("a", back.getSheet(0).getCellText(0, 0));
    }
}
