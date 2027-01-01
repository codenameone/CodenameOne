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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Styles in an `mc:AlternateContent` (as Hancom writes them): one font or cell format each,
/// read from the Fallback, so the ids after it still name the right entries; the Choice's
/// extension is written back around the format while its look is not edited.
class XlsxAlternateContentStyleTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
    private static final String MC = "<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/"
            + "markup-compatibility/2006\"><mc:Choice xmlns:hs=\"http://schemas.haansoft.com/office/spreadsheet/8.0\""
            + " Requires=\"hs\">";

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
        put(zip, "xl/styles.xml", "<styleSheet " + NS + "><fonts count=\"3\"><font><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/></font>" + MC + "<font hs:extension=\"1\"><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/><hs:ratio val=\"100\"/></font></mc:Choice><mc:Fallback><font><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/></font></mc:Fallback></mc:AlternateContent>"
                + "<font><i/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill>"
                + "<patternFill patternType=\"gray125\"/></fill></fills>"
                + "<cellXfs count=\"3\"><xf fontId=\"0\" fillId=\"0\"/>" + MC
                + "<xf fontId=\"0\" fillId=\"0\" applyAlignment=\"1\" hs:applyExtension=\"1\"><alignment"
                + " horizontal=\"center\"/><hs:parashape hs:lineSpacing=\"75\"/></xf></mc:Choice><mc:Fallback>"
                + "<xf fontId=\"0\" fillId=\"0\" applyAlignment=\"1\"><alignment horizontal=\"center\"/></xf>"
                + "</mc:Fallback></mc:AlternateContent><xf fontId=\"2\" fillId=\"0\" applyFont=\"1\"/></cellXfs>"
                + "</styleSheet>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\">"
                + "<c r=\"A1\" s=\"1\"><v>1</v></c><c r=\"B1\" s=\"2\"><v>2</v></c></row></sheetData></worksheet>");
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

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static String part(byte[] file, String name) throws IOException {
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                if (e.getName().equals(name)) {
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

    private static void check(Sheet s) {
        assertEquals(CellStyle.ALIGN_CENTER, s.getCellStyle(0, 0).getAlignment());
        assertFalse(s.getCellStyle(0, 0).isItalic());
        assertTrue(s.getCellStyle(0, 1).isItalic(), "the format after the alternate is the third, not the Fallback");
        assertEquals(CellStyle.ALIGN_GENERAL, s.getCellStyle(0, 1).getAlignment());
    }

    @Test
    void anAlternateIsOneFormatAndOneFont() throws IOException {
        check(read(file()).getSheet(0));
    }

    @Test
    void theChoiceIsWrittenBackWhileTheLookIsUnedited() throws IOException {
        byte[] saved = write(read(file()));
        String styles = part(saved, "xl/styles.xml");
        assertTrue(styles.indexOf("<hs:parashape hs:lineSpacing=\"75\"/>") > 0, styles);
        assertTrue(styles.indexOf("Requires=\"hs\"") > 0, styles);
        check(read(saved).getSheet(0));
    }

    @Test
    void anEditedLookLosesTheChoice() throws IOException {
        Workbook book = read(file());
        Sheet s = book.getSheet(0);
        s.setCellStyle(0, 0, s.getCellStyle(0, 0).withBold(true));
        String styles = part(write(book), "xl/styles.xml");
        assertFalse(styles.indexOf("parashape") > 0, styles);
    }
}
