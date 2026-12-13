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

import com.codename1.impl.office.PackagePassthrough;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Sparklines: kept by a sheet, moved with its rows, undone, and carried in an Excel file.
class SheetSparklineTest {
    private static final String OTHER_EXT = "<ext uri=\"{3A4CF648-6AED-40f4-86FF-DC5316D8AED3}\">"
            + "<x14:slicerList xmlns:x14=\"http://schemas.microsoft.com/office/spreadsheetml/2009/9/main\"/>"
            + "</ext>";

    private static Workbook book() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Q's");
        Sheet other = book.addSheet("Other");
        for (int c = 0; c < 4; c++) {
            s.setCellValue(0, c, Double.valueOf(c - 1));
            s.setCellValue(1, c, Double.valueOf(c * c));
            other.setCellValue(0, c, Double.valueOf(c));
        }
        List<SheetSparkline> list = new ArrayList<SheetSparkline>();
        list.add(new SheetSparkline(SheetSparkline.LINE, 0, 5, 0, 0, 0, 3).withMarkers(true));
        list.add(new SheetSparkline(SheetSparkline.LINE, 1, 5, 1, 0, 1, 3).withMarkers(true));
        list.add(new SheetSparkline(SheetSparkline.COLUMN, 2, 5, 1, 0, 1, 3).withColor(0xff8000));
        list.add(new SheetSparkline(SheetSparkline.WIN_LOSS, 3, 5, 0, 0, 0, 3));
        list.add(new SheetSparkline(SheetSparkline.LINE, 4, 5, 0, 0, 0, 3).withDataSheet("Other"));
        s.setSparklines(list);
        return book;
    }

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static Workbook read(byte[] file) throws IOException {
        return Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX);
    }

    @Test
    void valuesMovesAndUndo() {
        Workbook book = book();
        WorkbookHistory h = book.getHistory();
        Sheet s = book.getSheet(0);
        assertEquals(-1, s.getSparklines().get(0).values(s)[0], 0);
        assertEquals(2, s.getSparklines().get(4).values(s)[2], 0);
        s.insertColumns(0, 2);
        SheetSparkline moved = s.getSparklines().get(0);
        assertEquals(7, moved.getColumn());
        assertEquals(2, moved.getFirstColumn());
        assertEquals(0, s.getSparklines().get(4).getFirstColumn(), "values on another sheet stay put");
        h.undo();
        assertEquals(book().getSheet(0).getSparklines(), s.getSparklines());
        s.removeRows(0, 1);
        assertEquals(3, s.getSparklines().size(), "the one in the removed row, and the one of its values, went");
        s.setSparklines(new ArrayList<SheetSparkline>());
        h.undo();
        assertEquals(3, s.getSparklines().size());
    }

    @Test
    void roundTripsThroughExcel() throws IOException {
        Workbook book = book();
        byte[] file = write(book);
        String sheet = SpillingFunctionsTest.entry(file, "xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("<x14:sparklineGroup markers=\"1\" displayEmptyCellsAs=\"gap\">"), sheet);
        assertTrue(sheet.contains("<x14:sparklineGroup type=\"column\"") && sheet.contains("rgb=\"FFFF8000\"")
                && sheet.contains("type=\"stacked\""), sheet);
        assertTrue(sheet.contains("<xm:f>'Q''s'!A1:D1</xm:f><xm:sqref>F1</xm:sqref>"), sheet);
        assertTrue(sheet.contains("<xm:f>'Other'!A1:D1</xm:f>"), sheet);
        assertTrue(sheet.indexOf("</extLst>") > sheet.lastIndexOf("<pageMargins") || sheet.indexOf("<pageMargins") < 0);
        assertEquals(book.getSheet(0).getSparklines(), read(file).getSheet(0).getSparklines());
        assertEquals(book.getSheet(0).getSparklines(), read(write(read(file))).getSheet(0).getSparklines());
    }

    // a source with sparklines and another extension: a carrying save of the edited sheet
    // writes the sparklines the model has, once, and keeps the other extension
    @Test
    void aCarryingSaveOwnsTheSparklines() throws IOException {
        Map<String, String> parts = SheetChartXlsxTest.parts(write(book()));
        String sheet = parts.get("xl/worksheets/sheet1.xml");
        int list = sheet.indexOf("<extLst>") + 8;
        parts.put("xl/worksheets/sheet1.xml", sheet.substring(0, list) + OTHER_EXT + sheet.substring(list));
        byte[] src = SheetChartXlsxTest.zip(parts);

        Workbook edited = read(src);
        List<SheetSparkline> fewer = edited.getSheet(0).getSparklines();
        fewer.remove(0);
        edited.getSheet(0).setSparklines(fewer);
        String out = carried(src, edited);
        assertEquals(1, count(out, "<extLst>"), out);
        assertEquals(1, count(out, "{3A4CF648-6AED-40f4-86FF-DC5316D8AED3}"), out);
        assertEquals(1, count(out, "<x14:sparklineGroups"), out);
        assertEquals(4, count(out, "<x14:sparkline>"), out);

        Workbook none = read(src);
        none.getSheet(0).setSparklines(new ArrayList<SheetSparkline>());
        out = carried(src, none);
        assertEquals(-1, out.indexOf("sparkline"), "deleted stays deleted: " + out);
        assertEquals(1, count(out, "{3A4CF648-6AED-40f4-86FF-DC5316D8AED3}"), out);
    }

    private static String carried(byte[] src, Workbook book) throws IOException {
        ByteArrayOutputStream w = new ByteArrayOutputStream();
        book.writeForCarry(w);
        byte[] out = PackagePassthrough.carry(src, w.toByteArray(), new HashSet<String>());
        return SheetChartXlsxTest.parts(out).get("xl/worksheets/sheet1.xml");
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int at = s.indexOf(what); at >= 0; at = s.indexOf(what, at + 1)) {
            n++;
        }
        return n;
    }
}
