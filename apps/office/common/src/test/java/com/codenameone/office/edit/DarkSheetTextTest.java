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

import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridColumn;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A workbook exported by Google Sheets names black as every cell's font colour, explicitly,
/// with no fill. On a dark sheet that text must take the theme's text colour, as Numbers shows
/// it, while a filled cell keeps its fill with text that contrasts with it and a coloured font
/// stays the author's.
@CodenameOneTest
public class DarkSheetTextTest {
    // fonts: 0 explicit black, 1 theme 1 (dark 1), 2 a link blue; fills: 2 explicit white. The
    // cells use styles 1 to 4, as an exported workbook's do; style 0 is the workbook's default
    private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<fonts count=\"3\"><font><sz val=\"10.0\"/><color rgb=\"FF000000\"/><name val=\"Arial\"/></font>"
            + "<font><color theme=\"1\"/><name val=\"Arial\"/></font>"
            + "<font><u/><color rgb=\"FF1155CC\"/><name val=\"Arial\"/></font></fonts>"
            + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
            + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFFFFF\"/><bgColor rgb=\"FFFFFFFF\"/></patternFill></fill></fills>"
            + "<borders count=\"1\"><border/></borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"5\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs>"
            + "</styleSheet>";

    private static final String SHEET = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row r=\"1\">"
            + "<c r=\"A1\" s=\"1\" t=\"inlineStr\"><is><t>Salary</t></is></c>"
            + "<c r=\"B1\" s=\"2\" t=\"inlineStr\"><is><t>Revenue</t></is></c>"
            + "<c r=\"C1\" s=\"3\" t=\"inlineStr\"><is><t>Total</t></is></c>"
            + "<c r=\"D1\" s=\"4\" t=\"inlineStr\"><is><t>Link</t></is></c>"
            + "</row></sheetData></worksheet>";

    static byte[] fixture() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                    + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                    + "</Types>");
            put(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                    + "</Relationships>");
            put(zip, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                    + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                    + "<sheets><sheet name=\"November\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            put(zip, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + "</Relationships>");
            put(zip, "xl/styles.xml", STYLES);
            put(zip, "xl/worksheets/sheet1.xml", SHEET);
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String text) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @Test
    public void blackTextOnADarkSheetTakesTheThemeColour() throws Throwable {
        final byte[] xlsx = fixture();
        DocCommandsTest.onEdt(() -> {
            try {
                PartEditors.SheetEditor ed = new PartEditors.SheetEditor(
                        Workbook.read(new ByteArrayInputStream(xlsx), Workbook.Format.XLSX));
                DataGrid grid = ed.getGrid();
                // a dark theme's sheet
                grid.getUnselectedStyle().setBgColor(0x1e1e1e);
                assertEquals(-1, text(grid, 0), "explicit black on no fill takes the theme's text colour");
                assertEquals(-1, text(grid, 1), "the theme's dark 1 on no fill takes the theme's text colour");
                int onWhite = text(grid, 2);
                assertTrue(onWhite >= 0 && luma(onWhite) < 128000, "black on a white fill stays dark: " + onWhite);
                assertEquals(0xffffff, fill(grid, 2), "the fill is kept");
                assertEquals(0x1155cc, text(grid, 3), "a coloured font is kept");

                // the same file on a light sheet keeps its black
                grid.getUnselectedStyle().setBgColor(0xffffff);
                assertEquals(0, text(grid, 0));
            } catch (java.io.IOException ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static int text(DataGrid grid, int column) {
        GridColumn c = grid.getColumnForModel(column);
        return c.getStyler().getTextColor(grid, 0, c);
    }

    private static int fill(DataGrid grid, int column) {
        GridColumn c = grid.getColumnForModel(column);
        return c.getStyler().getFillColor(grid, 0, c);
    }

    private static int luma(int c) {
        return ((c >> 16) & 0xff) * 299 + ((c >> 8) & 0xff) * 587 + (c & 0xff) * 114;
    }
}
