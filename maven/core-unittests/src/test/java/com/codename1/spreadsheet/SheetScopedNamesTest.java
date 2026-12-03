/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A name defined by a sheet hides the workbook's name of the same spelling on that sheet
/// only, and keeps its scope through both formats and through sheet moves.
class SheetScopedNamesTest extends UITestBase {

    private static Workbook book() {
        Workbook book = new Workbook();
        Sheet a = book.addSheet("A");
        Sheet b = book.addSheet("B");
        a.setCellValue("A1", Double.valueOf(10));
        b.setCellValue("A1", Double.valueOf(20));
        book.setDefinedName("Rate", "A!$A$1");
        b.setDefinedName("Rate", "$A$1");
        a.setCellFormula("B1", "Rate*2");
        b.setCellFormula("B1", "Rate*2");
        return book;
    }

    private static double num(Sheet s, String cell) {
        return ((Number) s.getCellValue(cell)).doubleValue();
    }

    private static Workbook roundTrip(Workbook book, Workbook.Format format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), format);
    }

    private static String part(Workbook book, Workbook.Format format, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream c = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n = zip.read(buf); n > 0; n = zip.read(buf)) {
                    c.write(buf, 0, n);
                }
                return new String(c.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no " + name);
    }

    @Test
    void sheetNameHidesWorkbookNameOnItsSheetOnly() {
        Workbook book = book();
        assertEquals(20, num(book.getSheet("A"), "B1"), 0);
        assertEquals(40, num(book.getSheet("B"), "B1"), 0);
        assertEquals("B!$A$1", book.getSheet("B").getDefinedName("Rate"));
        assertEquals("A!$A$1", book.getDefinedName("Rate"));
        assertNull(book.getSheet("A").getDefinedName("Rate"));
    }

    @Test
    void sameNameInTwoScopesSurvivesBothFormats() throws IOException {
        for (Workbook.Format f : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            Workbook back = roundTrip(book(), f);
            assertEquals(1, back.getDefinedNames().length, f.toString());
            assertEquals(1, back.getSheet("B").getDefinedNames().length, f.toString());
            assertEquals(0, back.getSheet("A").getDefinedNames().length, f.toString());
            back.getSheet("B").setCellValue("A1", Double.valueOf(7));
            assertEquals(20, num(back.getSheet("A"), "B1"), 0, f.toString());
            assertEquals(14, num(back.getSheet("B"), "B1"), 0, f.toString());
        }
    }

    @Test
    void odsWritesSheetNamesInsideTheirTable() throws IOException {
        String content = part(book(), Workbook.Format.ODS, "content.xml");
        int tableB = content.indexOf("table:name=\"B\"");
        int local = content.indexOf("<table:named-expressions>", tableB);
        assertTrue(local > tableB && local < content.indexOf("</table:table>", tableB), content);
        assertTrue(content.indexOf("$B.$A$1") > 0, content);
    }

    @Test
    void xlsxLocalSheetIdFollowsAMovedSheet() throws IOException {
        Workbook book = book();
        book.moveSheet(1, 0);
        String wb = part(book, Workbook.Format.XLSX, "xl/workbook.xml");
        assertTrue(wb.indexOf("<definedName name=\"Rate\" localSheetId=\"0\">B!$A$1</definedName>") > 0, wb);
        Workbook back = roundTrip(book, Workbook.Format.XLSX);
        assertEquals("B", back.getSheet(0).getName());
        assertEquals(1, back.getSheet(0).getDefinedNames().length);
        assertEquals(40, num(back.getSheet("B"), "B1"), 0);
        assertEquals(20, num(back.getSheet("A"), "B1"), 0);
    }

    @Test
    void sheetInsertedBeforeAndRemovedKeepsIdsRight() throws IOException {
        Workbook book = book();
        book.addSheet("C");
        book.moveSheet(2, 0);
        Workbook back = roundTrip(book, Workbook.Format.XLSX);
        assertEquals(1, back.getSheet("B").getDefinedNames().length);
        book.removeSheet(book.getSheetCount() - 1);
        back = roundTrip(book, Workbook.Format.XLSX);
        assertEquals(1, back.getDefinedNames().length);
        assertEquals(20, num(back.getSheet("A"), "B1"), 0);
    }

    @Test
    void odsLocalNameAndBrokenWorkbookNameStayApart() throws IOException {
        String ns = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
                + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\"";
        String body = "<table:table table:name=\"Group\"><table:table-row><table:table-cell office:value-type=\"float\""
                + " office:value=\"5\"/></table:table-row><table:named-expressions><table:named-range table:name=\"Loc\""
                + " table:base-cell-address=\"$Group.$A$1\" table:cell-range-address=\"$Group.$A$1\"/>"
                + "</table:named-expressions></table:table><table:named-expressions><table:named-expression"
                + " table:name=\"Wb\" table:base-cell-address=\"$Group.$A$1\" table:expression=\"of:=[$#REF!.$A$1]\"/>"
                + "</table:named-expressions>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes);
        zip.putNextEntry(new ZipEntry("mimetype"));
        zip.write("application/vnd.oasis.opendocument.spreadsheet".getBytes("UTF-8"));
        zip.putNextEntry(new ZipEntry("content.xml"));
        zip.write(("<office:document-content" + ns + "><office:body><office:spreadsheet>" + body
                + "</office:spreadsheet></office:body></office:document-content>").getBytes("UTF-8"));
        zip.close();
        Workbook book = Workbook.read(new ByteArrayInputStream(bytes.toByteArray()), Workbook.Format.ODS);
        assertEquals("Group!$A$1", book.getSheet("Group").getDefinedName("Loc"));
        String content = part(book, Workbook.Format.ODS, "content.xml");
        int end = content.indexOf("</table:table>");
        int loc = content.indexOf("table:name=\"Loc\"");
        int wb = content.indexOf("table:name=\"Wb\"");
        assertTrue(loc > 0 && loc < end, content);
        assertTrue(wb > end, content);
    }
}
