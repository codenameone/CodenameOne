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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Theme colour references in cell styles: read, shown through the workbook theme, kept apart
/// from each other and written back.
class XlsxThemeColorTest {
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
                + "officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships/theme\" Target=\"theme/theme1.xml\"/></Relationships>");
        put(zip, "xl/styles.xml", "<styleSheet " + NS + "><fonts count=\"2\"><font><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/></font><font><sz val=\"11\"/><color theme=\"4\"/>"
                + "<name val=\"Calibri\"/></font></fonts><fills count=\"4\"><fill><patternFill patternType=\"none\"/>"
                + "</fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\">"
                + "<fgColor theme=\"4\" tint=\"0.39997558519241921\"/></patternFill></fill><fill>"
                + "<patternFill patternType=\"solid\"><fgColor theme=\"5\"/></patternFill></fill></fills>"
                + "<cellXfs count=\"4\"><xf fontId=\"0\" fillId=\"0\"/><xf fontId=\"1\" fillId=\"2\"/>"
                + "<xf fontId=\"0\" fillId=\"2\"/><xf fontId=\"0\" fillId=\"3\"/></cellXfs></styleSheet>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\">"
                + "<c r=\"A1\" s=\"1\"><v>1</v></c><c r=\"B1\" s=\"2\"><v>2</v></c><c r=\"C1\" s=\"3\"><v>3</v></c>"
                + "</row></sheetData></worksheet>");
        // the theme last, after the styles and sheets that use it
        put(zip, "xl/theme/theme1.xml", "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                + "<a:themeElements><a:clrScheme name=\"Office\"><a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/>"
                + "</a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"44546A\"/>"
                + "</a:dk2><a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2><a:accent1><a:srgbClr val=\"4472C4\"/></a:accent1>"
                + "<a:accent2><a:srgbClr val=\"ED7D31\"/></a:accent2></a:clrScheme></a:themeElements></a:theme>");
        zip.close();
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body.getBytes("UTF-8"));
        zip.closeEntry();
    }

    private static String part(byte[] file, String name) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (name.equals(e.getName())) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                        b.write(buf, 0, n);
                    }
                    return new String(b.toByteArray(), "UTF-8");
                }
            }
        }
        return null;
    }

    private static Workbook read(byte[] file) throws IOException {
        return Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX);
    }

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    @Test
    void themeColoursRenderThroughTheTheme() throws IOException {
        Sheet s = read(file()).getSheet(0);
        CellStyle a1 = s.getCellStyle(0, 0);
        assertFalse(a1.isDefault());
        assertEquals(0x4472c4, a1.getTextColor());
        assertEquals(4, a1.getTextThemeColor());
        assertEquals(4, a1.getFillThemeColor());
        assertEquals("0.39997558519241921", a1.getFillThemeTint());
        // Excel shows accent 1 lightened 40% as 8FAADC
        assertEquals(0x8faadc, a1.getFillColor());
        assertEquals(0xed7d31, s.getCellStyle(0, 2).getFillColor());
    }

    @Test
    void looksDifferingOnlyByThemeColourStayDistinct() throws IOException {
        Sheet s = read(file()).getSheet(0);
        CellStyle b1 = s.getCellStyle(0, 1);
        assertNotEquals(b1, s.getCellStyle(0, 2));
        assertNotEquals(b1, CellStyle.DEFAULT);
        CellStyle plain = CellStyle.DEFAULT.withFillTheme(4, null, 0x4472c4);
        assertNotEquals(plain, CellStyle.DEFAULT.withFillTheme(5, null, 0x4472c4));
        assertNotEquals(plain, CellStyle.DEFAULT.withFillTheme(4, "0.5", 0x4472c4));
        assertNotEquals(plain, CellStyle.DEFAULT.withFillColor(0x4472c4));
        assertEquals(plain, CellStyle.DEFAULT.withFillTheme(4, null, 0x4472c4));
        assertEquals(plain.hashCode(), CellStyle.DEFAULT.withFillTheme(4, null, 0x4472c4).hashCode());
    }

    @Test
    void anEditedLookWritesItsThemeReferences() throws IOException {
        Workbook book = read(file());
        Sheet s = book.getSheet(0);
        // an edit leaves the source markup behind, so the writer works from the model
        s.setCellStyle(0, 0, s.getCellStyle(0, 0).withBold(true));
        byte[] out = write(book);
        String styles = part(out, "xl/styles.xml");
        assertTrue(styles.contains("<color theme=\"4\"/>"), styles);
        assertTrue(styles.contains("<fgColor theme=\"4\" tint=\"0.39997558519241921\"/>"), styles);
        Sheet back = read(out).getSheet(0);
        CellStyle a1 = back.getCellStyle(0, 0);
        assertTrue(a1.isBold());
        assertEquals(4, a1.getTextThemeColor());
        assertEquals("0.39997558519241921", a1.getFillThemeTint());
        assertEquals(0x8faadc, a1.getFillColor());
        assertEquals(5, back.getCellStyle(0, 2).getFillThemeColor());
        // a new rgb colour replaces that theme reference only
        assertEquals(-1, a1.withFillColor(0x123456).getFillThemeColor());
        assertEquals(4, a1.withFillColor(0x123456).getTextThemeColor());
    }
}
