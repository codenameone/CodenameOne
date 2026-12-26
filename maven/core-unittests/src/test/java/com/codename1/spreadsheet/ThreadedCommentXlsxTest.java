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
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Threaded cell comments: the model, the XLSX round trip and the plain-comment fallback.
class ThreadedCommentXlsxTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";

    private static List<ThreadedComment> thread() {
        List<ThreadedComment> t = new ArrayList<ThreadedComment>();
        t.add(new ThreadedComment("{11111111-0000-0000-0000-000000000001}", null, "Ann", "2026-01-02T03:04:05.00",
                "Check <this> & that", true));
        t.add(new ThreadedComment("{11111111-0000-0000-0000-000000000002}",
                "{11111111-0000-0000-0000-000000000001}", "Bob", "2026-01-02T04:00:00.00", "Done", false));
        t.add(new ThreadedComment("{11111111-0000-0000-0000-000000000003}",
                "{11111111-0000-0000-0000-000000000001}", "Ann", "2026-01-03T04:00:00.00", "Thanks", false));
        return t;
    }

    private static Sheet roundTrip(Sheet s) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        s.getWorkbook().write(out, Workbook.Format.XLSX);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX).getSheet(0);
    }

    @Test
    void fallbackAndCommentedCells() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellComment(3, 1, "plain");
        List<ThreadedComment> legacy = s.getThreadedComments(3, 1);
        assertEquals(1, legacy.size());
        assertEquals("legacy-3-1", legacy.get(0).id);
        assertEquals("plain", legacy.get(0).text);
        assertNull(legacy.get(0).parentId);
        s.setThreadedComments(0, 2, thread());
        assertEquals("Ann: Check <this> & that\nBob: Done\nAnn: Thanks", s.getCellComment(0, 2));
        assertEquals(3, s.getThreadedComments(0, 2).size());
        int[][] cells = s.getCommentedCells();
        assertEquals(2, cells.length);
        assertEquals(0, cells[0][0]);
        assertEquals(2, cells[0][1]);
        assertEquals(3, cells[1][0]);
        s.setCellComment(0, 2, "edited");
        assertEquals(1, s.getThreadedComments(0, 2).size());
        s.setThreadedComments(0, 2, null);
        assertNull(s.getCellComment(0, 2));
        assertTrue(s.getThreadedComments(0, 2).isEmpty());
    }

    @Test
    void threadSurvivesRoundTrip() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setThreadedComments(1, 1, thread());
        s.setCellComment(4, 0, "just a note");
        Sheet back = roundTrip(s);
        List<ThreadedComment> t = back.getThreadedComments(1, 1);
        assertEquals(3, t.size());
        assertEquals("Ann", t.get(0).author);
        assertEquals("Check <this> & that", t.get(0).text);
        assertEquals("2026-01-02T03:04:05.00", t.get(0).date);
        assertTrue(t.get(0).resolved);
        assertNull(t.get(0).parentId);
        assertEquals("Bob", t.get(1).author);
        assertEquals(t.get(0).id, t.get(1).parentId);
        assertEquals("Thanks", t.get(2).text);
        assertFalse(t.get(1).resolved);
        assertEquals("just a note", back.getCellComment(4, 0));
        assertEquals(1, back.getThreadedComments(4, 0).size());
        assertEquals("Ann: Check <this> & that\nBob: Done\nAnn: Thanks", back.getCellComment(1, 1));
    }

    private static void put(ZipOutputStream zip, String name, String body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body.getBytes("UTF-8"));
        zip.closeEntry();
    }

    @Test
    void legacyOnlyFileStillReads() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships\"><sheets><sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/>"
                + "</sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c>"
                + "</row></sheetData></worksheet>");
        put(zip, "xl/worksheets/_rels/sheet1.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/comments\" Target=\"../comments1.xml\"/></Relationships>");
        put(zip, "xl/comments1.xml", "<comments " + NS + "><authors><author>Zed</author></authors><commentList>"
                + "<comment ref=\"A1\" authorId=\"0\"><text><t>old note</t></text></comment></commentList></comments>");
        zip.close();
        Sheet s = Workbook.read(new ByteArrayInputStream(bytes.toByteArray()), Workbook.Format.XLSX).getSheet(0);
        assertEquals("old note", s.getCellComment(0, 0));
        List<ThreadedComment> t = s.getThreadedComments(0, 0);
        assertEquals(1, t.size());
        assertEquals("old note", t.get(0).text);
        assertEquals(1, s.getCommentedCells().length);
    }
}
