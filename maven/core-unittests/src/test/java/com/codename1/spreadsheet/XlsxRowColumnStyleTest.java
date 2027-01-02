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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Row styles (`row s` with `customFormat`) and column styles (`col style`): read as the
/// sheet's own values, shown by empty cells, given to new cells, shifted by inserted and
/// deleted rows and columns, and written back.
class XlsxRowColumnStyleTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";

    private static byte[] file() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships\"><sheets><sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/>"
                + "</sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
        put(zip, "xl/styles.xml", "<styleSheet " + NS + "><fonts count=\"2\"><font><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill>"
                + "<patternFill patternType=\"gray125\"/></fill></fills>"
                + "<cellXfs count=\"3\"><xf fontId=\"0\" fillId=\"0\"/><xf fontId=\"1\" fillId=\"0\" applyFont=\"1\"/>"
                + "<xf numFmtId=\"10\" fontId=\"0\" fillId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>");
        // column C onwards percent, row 2 bold, row 4 explicitly plain over the column style
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><cols><col min=\"3\" max=\"16384\" width=\"9\""
                + " style=\"2\"/></cols><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row>"
                + "<row r=\"2\" s=\"1\" customFormat=\"1\"/><row r=\"4\" customFormat=\"1\"/>"
                + "</sheetData></worksheet>");
        zip.close();
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body.getBytes("UTF-8"));
        zip.closeEntry();
    }

    private static Workbook read(byte[] file) throws IOException {
        return Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX);
    }

    private static String sheetXml(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                if (e.getName().startsWith("xl/worksheets/sheet")) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                        b.write(buf, 0, n);
                    }
                    return new String(b.toByteArray(), "UTF-8");
                }
            }
        }
        return "";
    }

    @Test
    void readsRowAndColumnStylesAsValues() throws IOException {
        Sheet s = read(file()).getSheet(0);
        assertTrue(s.getRowStyle(1).isBold());
        assertTrue(s.getCellStyle(1, 0).isBold(), "an empty cell of a styled row shows the row's style");
        assertNull(s.getRowStyle(0));
        assertEquals("0.00%", s.getCellFormat(0, 2), "an empty cell of a styled column shows its format");
        assertEquals("0.00%", s.getCellFormat(9, 16000));
        assertEquals("General", s.getCellFormat(3, 2), "a plain row stands over the column's style");
        assertFalse(s.getCellStyle(0, 0).isBold());
    }

    @Test
    void newCellsTakeTheRowStyleThenTheColumnStyle() throws IOException {
        Sheet s = read(file()).getSheet(0);
        s.setCellValue(1, 0, "typed");
        assertTrue(s.getCellStyle(1, 0).isBold());
        s.setCellValue(6, 3, Double.valueOf(0.5));
        assertEquals("0.00%", s.getCellFormat(6, 3));
        s.setCellValue(6, 0, Double.valueOf(0.5));
        assertEquals("General", s.getCellFormat(6, 0));
    }

    @Test
    void writesThemBackAndRereads() throws IOException {
        Workbook book = read(file());
        String xml = sheetXml(book);
        assertTrue(xml.indexOf("customFormat=\"1\"") > 0, xml);
        assertTrue(xml.indexOf("max=\"16384\"") > 0, xml);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        Sheet again = read(out.toByteArray()).getSheet(0);
        assertTrue(again.getRowStyle(1).isBold());
        assertEquals("0.00%", again.getCellFormat(20, 200));
        assertEquals("General", again.getCellFormat(3, 2));
    }

    @Test
    void insertAndDeleteShiftThem() throws IOException {
        Sheet s = read(file()).getSheet(0);
        s.insertRows(0, 2);
        assertNull(s.getRowStyle(1));
        assertTrue(s.getRowStyle(3).isBold());
        s.removeRows(0, 1);
        assertTrue(s.getRowStyle(2).isBold());
        s.insertColumns(0, 1);
        assertEquals("General", s.getCellFormat(0, 2));
        assertEquals("0.00%", s.getCellFormat(0, 3));
        s.removeColumns(0, 2);
        assertEquals("0.00%", s.getCellFormat(0, 1));
        assertEquals("General", s.getCellFormat(0, 0));
    }

    @Test
    void settersChangeAndClear() throws IOException {
        Sheet s = read(file()).getSheet(0);
        s.setColumnStyle(0, CellStyle.DEFAULT.withBold(true));
        assertTrue(s.getCellStyle(10, 0).isBold());
        s.setColumnStyle(0, null);
        assertNull(s.getColumnStyle(0));
        s.setRowStyle(1, null);
        assertNull(s.getRowStyle(1));
    }

    @Test
    void rowAndColumnStylesAreUndoneAndRedone() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        CellStyle bold = CellStyle.DEFAULT.withBold(true);
        CellStyle italic = CellStyle.DEFAULT.withItalic(true);
        s.setRowStyle(2, bold);
        s.setColumnStyle(1, italic);
        s.setRowStyle(2, italic);
        h.undo();
        assertEquals(bold, s.getRowStyle(2));
        h.undo();
        assertNull(s.getColumnStyle(1));
        h.undo();
        assertNull(s.getRowStyle(2));
        assertFalse(h.canUndo());
        h.redo();
        assertEquals(bold, s.getRowStyle(2));
        h.redo();
        assertEquals(italic, s.getColumnStyle(1));
        s.setColumnStyle(1, null);
        h.undo();
        assertEquals(italic, s.getColumnStyle(1));
    }
}
