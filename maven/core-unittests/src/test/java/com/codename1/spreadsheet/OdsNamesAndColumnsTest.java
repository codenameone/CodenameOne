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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OpenDocument names, column runs, linked tables and empty bodies keep what the file had.
class OdsNamesAndColumnsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\"";
    private static final String ROW = "<table:table-row><table:table-cell office:value-type=\"float\""
            + " office:value=\"1\"/></table:table-row>";

    private static byte[] ods(String body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        zip.putNextEntry(new ZipEntry("mimetype"));
        zip.write("application/vnd.oasis.opendocument.spreadsheet".getBytes("UTF-8"));
        zip.putNextEntry(new ZipEntry("content.xml"));
        zip.write(("<office:document-content" + NS + "><office:body><office:spreadsheet>" + body
                + "</office:spreadsheet></office:body></office:document-content>").getBytes("UTF-8"));
        zip.close();
        return bytes.toByteArray();
    }

    private static Workbook read(byte[] file) throws IOException {
        return Workbook.read(new ByteArrayInputStream(file), Workbook.Format.ODS);
    }

    private static byte[] file(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.ODS);
        return out.toByteArray();
    }

    private static String content(Workbook book) throws IOException {
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file(book)));
        for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream c = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n = zip.read(buf); n > 0; n = zip.read(buf)) {
                    c.write(buf, 0, n);
                }
                return new String(c.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no content.xml");
    }

    @Test
    void namedRangesStayRangesAndExpressionsStayExpressions() throws IOException {
        Workbook book = read(ods("<table:table table:name=\"S\">" + ROW + "</table:table><table:named-expressions>"
                + "<table:named-range table:name=\"r\" table:base-cell-address=\"$S.$A$1\""
                + " table:cell-range-address=\"$S.$A$1:.$B$2\"/>"
                + "<table:named-expression table:name=\"e\" table:base-cell-address=\"$S.$A$1\""
                + " table:expression=\"of:=[$S.$A$1]\"/>"
                + "<table:named-expression table:name=\"bad\" table:base-cell-address=\"$S.$A$1\""
                + " table:expression=\"$#REF!.$A$1:$T$580\"/></table:named-expressions>"));
        String c = content(book);
        assertTrue(c.indexOf("<table:named-range table:name=\"r\" table:cell-range-address=\"$S.$A$1:.$B$2\"") >= 0, c);
        assertTrue(c.indexOf("<table:named-expression table:name=\"e\"") >= 0, c);
        assertTrue(c.indexOf("table:name=\"bad\" table:expression=\"$#REF!.$A$1:$T$580\"") >= 0, c);
        // redefined by the application, the file's choice of element no longer applies
        book.setDefinedName("e", "S!$B$2");
        assertTrue(content(book).indexOf("<table:named-range table:name=\"e\"") >= 0);
    }

    @Test
    void columnsOfOneWidthAreOneRun() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue(0, 0, "x");
        for (int c = 0; c < 16384; c++) {
            s.setColumnWidth(c, c < 2 ? 20 : 10);
        }
        String c = content(book);
        assertTrue(c.length() < 20000, "content is " + c.length() + " characters");
        assertTrue(c.indexOf("table:number-columns-repeated=\"16382\"") >= 0, c);
        Sheet back = read(file(book)).getSheet(0);
        assertEquals(20, back.getColumnWidth(1), 0.5);
        assertEquals(10, back.getColumnWidth(16383), 0.5);
    }

    @Test
    void linkedTablesAreNotSheetsAndZeroColumnsAreNothing() throws IOException {
        Workbook book = read(ods("<table:table table:name=\"S\"><table:table-column table:number-columns-repeated=\"0\"/>"
                + ROW + "</table:table><table:table table:name=\"'file:///x.ods'#S\">"
                + "<table:table-source xmlns:xlink=\"http://www.w3.org/1999/xlink\" xlink:href=\"file:///x.ods\"/>"
                + ROW + "</table:table>"));
        assertEquals(1, book.getSheetCount());
        assertEquals("S", book.getSheet(0).getName());
    }

    @Test
    void anEmptySpreadsheetBodyIsOneEmptySheet() throws IOException {
        assertEquals(1, read(ods("")).getSheetCount());
    }
}
