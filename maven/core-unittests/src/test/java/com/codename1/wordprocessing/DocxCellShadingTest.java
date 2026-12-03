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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Word cell's shading markup survives a save while the shading is unedited.
class DocxCellShadingTest extends UITestBase {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static String cell(String shd) {
        return "<w:tc><w:tcPr><w:tcW w:w=\"2000\" w:type=\"dxa\"/>" + shd + "</w:tcPr><w:p><w:r><w:t>x</w:t>"
                + "</w:r></w:p></w:tc>";
    }

    private static byte[] docx(String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(out);
        String[][] parts = {
            {"[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/"
                + "vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType="
                + "\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/"
                + "vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>"},
            {"_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target="
                + "\"word/document.xml\"/></Relationships>"},
            {"word/document.xml", "<?xml version=\"1.0\"?><w:document xmlns:w=\"" + W + "\"><w:body>" + body
                + "</w:body></w:document>"}};
        for (String[] p : parts) {
            z.putNextEntry(new ZipEntry(p[0]));
            z.write(p[1].getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return out.toByteArray();
    }

    private static String written(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = z.read(buf)) > 0) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        throw new AssertionError("no document part");
    }

    private static Table table(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof Table) {
                return (Table) b;
            }
        }
        throw new AssertionError("no table");
    }

    @Test
    void autoFillPatternAndThemeFillAreWrittenAsRead() throws IOException {
        String auto = "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"auto\"/>";
        String pattern = "<w:shd w:val=\"pct25\" w:color=\"FFFF00\" w:fill=\"auto\"/>";
        String themed = "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"000000\" w:themeFill=\"text1\"/>";
        String body = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/>"
                + "<w:gridCol w:w=\"2000\"/></w:tblGrid><w:tr>" + cell(auto) + cell(pattern) + cell(themed)
                + "</w:tr></w:tbl><w:p/>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        Table t = table(d);
        assertTrue(t.cellFormat(0, 0).clearsFill());
        assertEquals(0, t.cellFormat(0, 2).shading);
        String xml = written(d);
        assertTrue(xml.indexOf(auto) > 0, xml);
        assertTrue(xml.indexOf(pattern) > 0, xml);
        assertTrue(xml.indexOf(themed) > 0, xml);
        assertNull(t.cellFormat(0, 2).withShading(0xff0000).docxShd());
        assertNull(t.cellFormat(0, 2).withVerticalAlign(Table.CellFormat.CENTER).withShading(0x00ff00)
                .docxShd());
        assertEquals(themed, t.cellFormat(0, 2).withVerticalAlign(Table.CellFormat.CENTER).docxShd());
    }

    @Test
    void cellBordersWithInsideSidesAreWrittenAsReadUntilChanged() throws IOException {
        String borders = "<w:tcBorders><w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"FF0000\"/>"
                + "<w:left w:val=\"nil\"/><w:insideH w:val=\"single\" w:sz=\"12\" w:space=\"0\" "
                + "w:color=\"00FF00\"/><w:insideV w:val=\"dotted\" w:sz=\"8\" w:space=\"0\" "
                + "w:color=\"0000FF\"/></w:tcBorders>";
        String body = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid><w:tr>" + cell(borders)
                + "</w:tr></w:tbl><w:p/>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        Table t = table(d);
        assertEquals(0xff0000, t.cellFormat(0, 0).borderColor);
        String xml = written(d);
        assertTrue(xml.indexOf(borders) > 0, xml);
        assertNull(t.cellFormat(0, 0).withBorder(2, 0x123456).docxBorders());
        assertEquals(borders, t.cellFormat(0, 0).withVerticalAlign(Table.CellFormat.CENTER).docxBorders());
    }
}
