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

import com.codename1.impl.office.CompoundFileWriter;
import com.codename1.junit.UITestBase;
import com.codename1.pdf.PdfDocument;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the file formats say in more ways than one, and what a save has to keep of it.
class SpreadsheetFileDetailsTest extends UITestBase {
    static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private static byte[] zip(String... namesAndParts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        for (int i = 0; i < namesAndParts.length; i += 2) {
            zip.putNextEntry(new ZipEntry(namesAndParts[i]));
            zip.write(namesAndParts[i + 1].getBytes("UTF-8"));
            zip.closeEntry();
        }
        zip.close();
        return bytes.toByteArray();
    }

    static byte[] part(byte[] file, String name) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (name.equals(e.getName())) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                        b.write(buf, 0, n);
                    }
                    return b.toByteArray();
                }
            }
        }
        return new byte[0];
    }

    /// A workbook read from a sheet's rows, a styles part, and what comes before the rows.
    static Workbook xlsx(String rows, String styles, String... before) throws IOException {
        StringBuilder sheet = new StringBuilder("<worksheet xmlns=\"" + MAIN + "\">");
        for (String b : before) {
            sheet.append(b);
        }
        sheet.append("<sheetData>");
        sheet.append(before.length > 0 ? "" : rows).append("</sheetData></worksheet>");
        return Workbook.read(new ByteArrayInputStream(zip("[Content_Types].xml", "<Types/>",
                "xl/workbook.xml", "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + REL + "\">"
                        + "<sheets><sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels", "<Relationships>"
                        + "<Relationship Id=\"rId1\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"" + REL + "/styles\" Target=\"styles.xml\"/></Relationships>",
                "xl/styles.xml", styles == null ? "<styleSheet xmlns=\"" + MAIN + "\"/>" : styles,
                "xl/worksheets/sheet1.xml", sheet.toString())), Workbook.Format.XLSX);
    }

    static String saved(Workbook book, String part) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return new String(part(out.toByteArray(), part), "UTF-8");
    }

    static Workbook again(Workbook book, Workbook.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, f);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    // ------------------------------------------------------------------ xlsx

    @Test
    void twoBordersOfOneKindStayTwo() throws IOException {
        String side = "<border><left style=\"thin\"><color rgb=\"";
        Workbook b = xlsx("<row r=\"1\"><c r=\"A1\" s=\"1\"><v>1</v></c><c r=\"B1\" s=\"2\"><v>2</v></c></row>",
                "<styleSheet xmlns=\"" + MAIN + "\"><fonts count=\"1\"><font/></fonts><fills count=\"1\"><fill/></fills>"
                + "<borders count=\"3\"><border/>" + side + "FFFF0000\"/></left></border>" + side
                + "FF0000FF\"/></left></border></borders><cellXfs count=\"3\"><xf/><xf borderId=\"1\" applyBorder=\"1\"/>"
                + "<xf borderId=\"2\" applyBorder=\"1\"/></cellXfs></styleSheet>");
        String styles = saved(b, "xl/styles.xml");
        assertTrue(styles.indexOf("FFFF0000") >= 0 && styles.indexOf("FF0000FF") >= 0, styles);
        String sheet = saved(b, "xl/worksheets/sheet1.xml");
        assertFalse(attr(sheet, "r=\"A1\" s=").equals(attr(sheet, "r=\"B1\" s=")), sheet);
    }

    private static String attr(String xml, String before) {
        int at = xml.indexOf(before);
        assertTrue(at >= 0, xml);
        return xml.substring(at + before.length() + 1, xml.indexOf('"', at + before.length() + 1));
    }

    @Test
    void theFirstCellFormatMayBeBold() throws IOException {
        Workbook b = xlsx("<row r=\"1\"><c r=\"A1\" s=\"0\"><v>1</v></c></row>", "<styleSheet xmlns=\"" + MAIN
                + "\"><fonts count=\"2\"><font><sz val=\"11\"/></font><font><b/><sz val=\"11\"/></font></fonts>"
                + "<cellXfs count=\"1\"><xf fontId=\"1\" applyFont=\"1\"/></cellXfs></styleSheet>");
        assertTrue(b.getSheet(0).getCellStyle(0, 0).isBold());
        assertTrue(again(b, Workbook.Format.XLSX).getSheet(0).getCellStyle(0, 0).isBold());
    }

    @Test
    void aRuleWithAPrefixIsKept() throws IOException {
        String sheet = "<x:worksheet xmlns:x=\"" + MAIN + "\"><x:sheetData/><x:conditionalFormatting sqref=\"A1:A3\">"
                + "<x:cfRule type=\"dataBar\" priority=\"1\"><x:dataBar><x:cfvo type=\"min\"/><x:cfvo type=\"max\"/>"
                + "<x:color rgb=\"FF638EC6\"/></x:dataBar></x:cfRule></x:conditionalFormatting></x:worksheet>";
        Workbook b = Workbook.read(new ByteArrayInputStream(zip("[Content_Types].xml", "<Types/>",
                "xl/workbook.xml", "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + REL + "\">"
                        + "<sheets><sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels", "<Relationships><Relationship Id=\"rId1\" Type=\"" + REL
                        + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
                "xl/worksheets/sheet1.xml", sheet)), Workbook.Format.XLSX);
        String out = saved(b, "xl/worksheets/sheet1.xml");
        assertTrue(out.indexOf("dataBar") >= 0, out);
        assertTrue(out.indexOf("xmlns:x=\"" + MAIN + "\"") >= 0, out);
    }

    @Test
    void aTableStyleIsKeptWithoutAnyConditionalFormat() throws IOException {
        Workbook b = xlsx("", "<styleSheet xmlns=\"" + MAIN + "\"><dxfs count=\"1\"><dxf><font><b/></font></dxf></dxfs>"
                + "<tableStyles count=\"1\"><tableStyle name=\"Mine\" count=\"1\"><tableStyleElement type=\"headerRow\""
                + " dxfId=\"0\"/></tableStyle></tableStyles></styleSheet>");
        String styles = saved(b, "xl/styles.xml");
        assertTrue(styles.indexOf("name=\"Mine\"") >= 0, styles);
        assertTrue(styles.indexOf("<dxfs count=\"1\">") >= 0, styles);
    }

    @Test
    void aPrefixOfAnyNameIsReadInAChartsFormulas() {
        SheetChart c = new SheetChart(SheetChart.COLUMN, 0, 0, 3, 1);
        c.xlsxSource = "<c_2:chartSpace><c_2:f>S!$B$5:$B$9</c_2:f></c_2:chartSpace>";
        SheetChart moved = c.shifted("S", true, 4, 1);
        assertTrue(moved.xlsxSource.indexOf("$B$6:$B$10") >= 0, moved.xlsxSource);
    }

    @Test
    void picturesDifferInWhatTheFileSaysOfThem() {
        SheetPicture a = new SheetPicture(new byte[] {1}, "image/png", 0, 0, 1, 1);
        SheetPicture b = new SheetPicture(new byte[] {1}, "image/png", 0, 0, 1, 1);
        assertEquals(a, b);
        b.xlsxCrop = "<a:srcRect l=\"10000\"/>";
        assertFalse(a.equals(b));
    }

    // ------------------------------------------------------------------ ods

    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:calcext=\"urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\"";

    private static String cellStyle(String name, String parent, String properties) {
        return "<style:style style:name=\"" + name + "\" style:family=\"table-cell\""
                + (parent == null ? "" : " style:parent-style-name=\"" + parent + "\"") + ">" + properties + "</style:style>";
    }

    /// Reads a table, with its styles in `content.xml` or in a `styles.xml` that comes after it.
    private static Sheet ods(String styles, boolean after, String table) throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>" + (after ? "" : styles)
                + "</office:automatic-styles><office:body><office:spreadsheet><table:table table:name=\"S\">" + table
                + "</table:table></office:spreadsheet></office:body></office:document-content>";
        return Workbook.read(new ByteArrayInputStream(zip("content.xml", content, "styles.xml",
                "<office:document-styles" + NS + "><office:styles>" + (after ? styles : "")
                + "</office:styles></office:document-styles>")), Workbook.Format.ODS).getSheet(0);
    }

    private static final String BOLD = "<style:text-properties fo:font-weight=\"bold\"/>";
    private static final String RED = "<style:table-cell-properties fo:background-color=\"#ff0000\"/>";
    private static final String ONE = "<table:table-cell office:value-type=\"float\" office:value=\"1\"";

    @Test
    void odsRowHeightsPastAThousand() throws IOException {
        Sheet s = ods("<style:style style:name=\"ro\" style:family=\"table-row\"><style:table-row-properties "
                + "style:row-height=\"20mm\"/></style:style>", false, "<table:table-row table:style-name=\"ro\" "
                + "table:number-rows-repeated=\"1100\"><table:table-cell/></table:table-row><table:table-row>" + ONE
                + "/></table:table-row>");
        assertTrue(s.getRowHeight(1099) > 50);
        assertFalse(s.getRowHeight(1100) > 0);
    }

    @Test
    void odsStylesAreBasedOnOthers() throws IOException {
        Sheet s = ods(cellStyle("C", "P", RED) + cellStyle("P", null, BOLD) + cellStyle("L", "L2", RED)
                + cellStyle("L2", "L", ""), false, "<table:table-row>" + ONE + " table:style-name=\"C\"/>" + ONE
                + " table:style-name=\"L\"/></table:table-row>");
        assertTrue(s.getCellStyle(0, 0).isBold());
        assertEquals(0xff0000, s.getCellStyle(0, 0).getFillColor());
        assertEquals(0xff0000, s.getCellStyle(0, 1).getFillColor(), "two styles based on each other are read");
    }

    @Test
    void odsStylesMayComeAfterTheCells() throws IOException {
        Sheet s = ods(cellStyle("C", null, RED), true, "<table:table-row><table:table-cell table:style-name=\"C\"/>" + ONE
                + "/></table:table-row><calcext:conditional-formats><calcext:conditional-format "
                + "calcext:target-range-address=\"S.B1:S.B1\"><calcext:condition calcext:apply-style-name=\"C\" "
                + "calcext:value=\"=1\"/></calcext:conditional-format></calcext:conditional-formats>");
        assertEquals(0xff0000, s.getCellStyle(0, 0).getFillColor());
        assertEquals(0xff0000, s.getEffectiveCellStyle(0, 1).getFillColor());
    }

    @Test
    void odsCellsAlikeKeepTheirLinksAndFills() throws IOException {
        Sheet s = ods(cellStyle("C", null, RED), false, "<table:table-row table:number-rows-repeated=\"2\">"
                + "<table:table-cell office:value-type=\"string\" table:number-columns-repeated=\"2\"><text:p>"
                + "<text:a xlink:href=\"https://example.com/\">x</text:a></text:p></table:table-cell>"
                + "<table:table-cell table:style-name=\"C\" table:number-columns-repeated=\"2\"/></table:table-row>"
                + "<table:table-row>" + ONE + "/></table:table-row>");
        for (int r = 0; r < 2; r++) {
            assertEquals("https://example.com/", s.getCellLink(r, 0));
            assertEquals("https://example.com/", s.getCellLink(r, 1));
            assertEquals(0xff0000, s.getCellStyle(r, 2).getFillColor());
            assertEquals(0xff0000, s.getCellStyle(r, 3).getFillColor());
            assertTrue(s.getCellStyle(r, 4).isDefault());
        }
    }

    @Test
    void odsCommentsKeepTabsAndSpaces() throws IOException {
        Workbook b = new Workbook();
        b.addSheet("S").setCellValue(0, 0, "x");
        b.getSheet(0).setCellComment(0, 0, "a\tb   c\nd");
        assertEquals("a\tb   c\nd", again(b, Workbook.Format.ODS).getSheet(0).getCellComment(0, 0));
    }

    @Test
    void bothFormatsKeepTheStylesOfRowsAndColumns() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(0, 0, "x");
        s.setColumnStyle(2, CellStyle.DEFAULT.withFillColor(0x00ff00));
        s.setColumnStyle(3, CellStyle.DEFAULT.withFillColor(0x00ff00));
        s.setRowStyle(4, CellStyle.DEFAULT.withBold(true));
        s.setCellStyle(1, 2, CellStyle.DEFAULT);
        s.setCellValue(0, 3, "plain");
        s.setCellStyle(0, 3, CellStyle.DEFAULT);
        for (int i = 10; i < 2000; i++) {
            s.setRowHeight(i, 30);
        }
        for (Workbook.Format f : new Workbook.Format[] {Workbook.Format.ODS, Workbook.Format.XLSX}) {
            Sheet r = again(b, f).getSheet(0);
            assertEquals(0x00ff00, r.getCellStyle(900, 2).getFillColor());
            assertEquals(0x00ff00, r.getCellStyle(0, 2).getFillColor());
            assertTrue(r.getCellStyle(0, 4).isDefault());
            assertTrue(r.getCellStyle(4, 9).isBold());
            assertTrue(r.getCellStyle(1, 2).isDefault(), "an empty plain cell in a filled column");
            assertTrue(r.getCellStyle(0, 3).isDefault(), "a plain cell with a value in a filled column");
            assertEquals(30, r.getRowHeight(1999), 0.1);
            assertFalse(r.getRowHeight(2000) > 0);
        }
    }

    @Test
    void odsKeepsEveryStyledEmptyCellOfAForm() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        for (int r = 0; r < 200; r++) {
            for (int c = 0; c < 60; c++) {
                s.setCellStyle(r, c, CellStyle.DEFAULT.withFillColor(r * 60 + c));
            }
        }
        s.setCellFormat(210, 1, "0.00%");
        Sheet r = again(b, Workbook.Format.ODS).getSheet(0);
        for (int i = 0; i < 200; i++) {
            assertEquals(i * 60 + 59, r.getCellStyle(i, 59).getFillColor(), "row " + i);
        }
        assertEquals("0.00%", r.getCellFormat(210, 1));
    }

    @Test
    void stylesOfManyColumnsAreNotSearchedForEveryCell() throws IOException {
        StringBuilder cols = new StringBuilder("<cols>");
        for (int i = 1; i <= 16000; i++) {
            cols.append("<col min=\"").append(i).append("\" max=\"").append(i).append("\" style=\"1\"/>");
        }
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 400000; i++) {
            rows.append("<c r=\"XFD1\"/>");
        }
        long t = System.currentTimeMillis();
        Workbook b = xlsx("", "<styleSheet xmlns=\"" + MAIN + "\"><cellXfs count=\"2\"><xf/><xf numFmtId=\"2\"/></cellXfs></styleSheet>",
                cols.append("</cols>").toString(), "<sheetData><row r=\"1\">" + rows + "</row></sheetData>");
        assertEquals("0.00", b.getSheet(0).getCellFormat(5, 5));
        assertTrue(System.currentTimeMillis() - t < 15000);
    }

    @Test
    void savingManyStyledRowsIsQuick() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        for (int i = 0; i < 60000; i++) {
            s.setRowStyle(i, CellStyle.DEFAULT.withBold(true));
            s.setRowHeight(i, 30);
        }
        long t = System.currentTimeMillis();
        b.write(new ByteArrayOutputStream(), Workbook.Format.ODS);
        assertTrue(System.currentTimeMillis() - t < 15000);
    }

    @Test
    void aPlainCellOfAStyledColumnNamesItsStyle() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setColumnStyle(2, CellStyle.DEFAULT.withFillColor(0xff00));
        s.setCellStyle(3, 2, CellStyle.DEFAULT);
        String saved = saved(b, "xl/worksheets/sheet1.xml");
        assertTrue(saved.indexOf("<c r=\"C4\" s=\"0\"") >= 0, saved);
    }

    @Test
    void printAreasFollowTheirCellsAndOnlyTheirOwnSheet() throws IOException {
        StringBuilder sheets = new StringBuilder();
        StringBuilder rels = new StringBuilder();
        String[] names = {"Data", "MyData"};
        for (int i = 0; i < 2; i++) {
            sheets.append("<sheet name=\"").append(names[i]).append("\" sheetId=\"").append(i + 1).append("\" r:id=\"rId")
                    .append(i + 1).append("\"/>");
            rels.append("<Relationship Id=\"rId").append(i + 1).append("\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/sheet")
                    .append(i + 1).append(".xml\"/>");
        }
        String sheet = "<worksheet xmlns=\"" + MAIN + "\"><sheetData/></worksheet>";
        Workbook b = Workbook.read(new ByteArrayInputStream(zip("[Content_Types].xml", "<Types/>", "xl/workbook.xml",
                "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + REL + "\"><sheets>" + sheets + "</sheets><definedNames>"
                + "<definedName name=\"_xlnm.Print_Area\" localSheetId=\"1\">MyData!$A$1:$B$2,MyData!$D$4:$E$5</definedName>"
                + "</definedNames></workbook>", "xl/_rels/workbook.xml.rels", "<Relationships>" + rels + "</Relationships>",
                "xl/worksheets/sheet1.xml", sheet, "xl/worksheets/sheet2.xml", sheet)), Workbook.Format.XLSX);
        WorkbookHistory h = b.getHistory();
        b.renameSheet(0, "Other");
        b.getSheet(1).insertRows(2, 5);
        String saved = saved(b, "xl/workbook.xml");
        assertTrue(saved.indexOf("MyData!$A$1:$B$2,MyData!$D$9:$E$10") >= 0, saved);
        h.undo();
        saved = saved(b, "xl/workbook.xml");
        assertTrue(saved.indexOf("MyData!$A$1:$B$2,MyData!$D$4:$E$5") >= 0, saved);
        b.getSheet(1).removeRows(0, 2);
        saved = saved(b, "xl/workbook.xml");
        assertTrue(saved.indexOf(">MyData!$D$2:$E$3<") >= 0, saved);
    }

    // ------------------------------------------------------------------ xls

    private static void record(ByteArrayOutputStream out, int type, int... body) {
        out.write(type & 0xff);
        out.write(type >> 8);
        out.write(body.length & 0xff);
        out.write(body.length >> 8);
        for (int b : body) {
            out.write(b);
        }
    }

    /// A workbook of sheets `S1`, `S2` and `S3`, the first with a formula of the given tokens in
    /// A1 whose cached value is 0.
    private static Workbook xls(int[] supBook, int[] externSheet, int... tokens) throws IOException {
        int[] formula = new int[22 + tokens.length];
        formula[20] = tokens.length;
        System.arraycopy(tokens, 0, formula, 22, tokens.length);
        ByteArrayOutputStream cell = new ByteArrayOutputStream();
        record(cell, 6, formula);
        ByteArrayOutputStream names = new ByteArrayOutputStream();
        if (supBook != null) {
            record(names, 0x1ae, supBook);
        }
        if (externSheet != null) {
            record(names, 0x17, externSheet);
        }
        return xlsOf(cell, null, names);
    }

    private static Workbook xlsOf(ByteArrayOutputStream cells, ByteArrayOutputStream looks, ByteArrayOutputStream names)
            throws IOException {
        int[] bof = {0, 6, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        ByteArrayOutputStream sheet = new ByteArrayOutputStream();
        int[] start = bof.clone();
        start[2] = 0x10;
        record(sheet, 0x809, start);
        sheet.write(cells.toByteArray());
        record(sheet, 0x0a);
        int globals = 20 + 3 * 14 + (looks == null ? 0 : looks.size()) + (names == null ? 0 : names.size()) + 4;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        record(all, 0x809, bof);
        if (looks != null) {
            all.write(looks.toByteArray());
        }
        for (int i = 1; i <= 3; i++) {
            int at = globals + (i == 1 ? 0 : sheet.size());
            record(all, 0x85, at & 0xff, at >> 8, 0, 0, 0, 0, 2, 0, 'S', '0' + i);
        }
        if (names != null) {
            all.write(names.toByteArray());
        }
        record(all, 0x0a);
        assertEquals(globals, all.size());
        all.write(sheet.toByteArray());
        record(all, 0x809, start);
        record(all, 0x0a);
        while (all.size() < 5000) {
            all.write(0);
        }
        Map<String, byte[]> streams = new HashMap<String, byte[]>();
        streams.put("Workbook", all.toByteArray());
        return Workbook.read(new ByteArrayInputStream(CompoundFileWriter.write(streams)), Workbook.Format.XLS);
    }

    private static Object calculated(int... tokens) throws IOException {
        Workbook b = xls(null, null, tokens);
        b.recalculate();
        return b.getSheet(0).getCellValue(0, 0);
    }

    private static int[] ints(int... values) {
        int[] out = new int[values.length * 3];
        for (int i = 0; i < values.length; i++) {
            out[i * 3] = 0x1e;
            out[i * 3 + 1] = values[i];
        }
        return out;
    }

    private static int[] then(int[] a, int... b) {
        int[] out = new int[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    @Test
    void xlsOperandsKeepTheirGroups() throws IOException {
        assertEquals(Double.valueOf(2), calculated(then(ints(1, 2, 3), 4, 4)), "1-(2-3)");
        assertEquals(Double.valueOf(9), calculated(then(then(ints(1, 2), 3), then(ints(3), 5))), "(1+2)*3");
        assertEquals(Double.valueOf(-3), calculated(then(ints(1, 2), 3, 0x13)), "-(1+2)");
        assertEquals(Double.valueOf(0.03), calculated(then(ints(1, 2), 3, 0x14)), "(1+2)%");
        assertEquals(Double.valueOf(7), calculated(then(ints(1, 2, 3), 5, 3)), "1+2*3");
        assertEquals("=1+2*3", xls(null, null, then(ints(1, 2, 3), 5, 3)).getSheet(0).getCellFormula(0, 0));
    }

    @Test
    void xlsReferencesToOtherFilesAndRunsOfSheetsKeepTheirValue() throws IOException {
        int[] own = {3, 0, 1, 4};
        int[] ref = {0x3a, 0, 0, 1, 0, 1, 0xc0};
        assertEquals("='S2'!B2", xls(own, new int[] {1, 0, 0, 0, 1, 0, 1, 0}, ref).getSheet(0).getCellFormula(0, 0));
        assertNull(xls(own, new int[] {1, 0, 0, 0, 0, 0, 2, 0}, ref).getSheet(0).getCellFormula(0, 0), "S1:S3!B2");
        assertNull(xls(new int[] {1, 0, 1, 0, 0, 'x'}, new int[] {1, 0, 0, 0, 1, 0, 1, 0}, ref).getSheet(0)
                .getCellFormula(0, 0), "a cell of another file");
    }

    // ------------------------------------------------------------------ pdf

    private static String content(PdfDocument pdf) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pdf.setCompress(false).save(out);
        return new String(out.toByteArray(), "ISO-8859-1");
    }

    @Test
    void fittingCountsThePagesThereAre() {
        for (int points = 200; points <= 500; points += 50) {
            Workbook b = new Workbook();
            Sheet s = b.addSheet("S");
            for (int c = 0; c < 3; c++) {
                s.setCellValue(0, c, "x");
                s.setColumnWidth(c, points / 5.5);
            }
            int pages = SheetPdfExport.toPdf(b, new SheetPdfExport.Options().fitTo(2, 0)).getPageCount();
            assertTrue(pages <= 2, points + " points: " + pages);
        }
    }

    @Test
    void aMergedCellGoesOnOverThePage() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(59, 1, "end");
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withFillColor(0xff0000));
        s.addMergedRegion(0, 0, 59, 0);
        PdfDocument pdf = SheetPdfExport.toPdf(b);
        assertEquals(2, pdf.getPageCount());
        String all = content(pdf);
        int first = all.indexOf("1 0 0 rg");
        assertTrue(first >= 0 && all.indexOf("1 0 0 rg", first + 1) > 0, "the fill is on both pages");
    }

    @Test
    void aWrappedRowIsMeasuredInTheFontItIsDrawnIn() {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(0, 0, "mmmm");
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withWrap(true));
        s.setColumnWidth(0, 7);
        float plain = SheetPdfExport.rowPoints(s, 0);
        // the widest column in which the plain text still takes two lines less one
        for (double w = 4; w < 12 && plain > 20 || w == 4; w += 0.05) {
            s.setColumnWidth(0, w);
            plain = SheetPdfExport.rowPoints(s, 0);
        }
        s.addConditionalFormat(ConditionalFormat.contains(0, 0, 0, 0, "m", CellStyle.DEFAULT.withBold(true)));
        assertTrue(SheetPdfExport.rowPoints(s, 0) > plain, "bold needs another line");
    }

    @Test
    void aRowWiderThanThePageIsPrintedWhole() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(0, 0, "one");
        s.setColumnWidth(0, 250);
        s.setCellValue(0, 1, "two");
        int across = SheetPdfExport.toPdf(b).getPageCount();
        assertEquals(4, across);
        assertEquals(4, SheetPdfExport.toPdf(b, new SheetPdfExport.Options().headings(true)).getPageCount());
        assertTrue(SheetPdfExport.toPdf(b, new SheetPdfExport.Options().fitTo(1, 0)).getPageCount() == 1);
        // each page shows the part after the one before, moved back by what those showed
        String wide = content(SheetPdfExport.toPdf(b));
        java.util.List<Integer> moved = new java.util.ArrayList<Integer>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^1 0 0 1 (-[0-9.]+) -?0 cm").matcher(wide);
        while (m.find()) {
            moved.add(Integer.valueOf(Math.round(Float.parseFloat(m.group(1)))));
        }
        // the width of A4 without its margins
        assertEquals(java.util.Arrays.asList(-523, -1047), moved, wide);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            text.append(i == 0 ? "" : "\n").append("line").append(i);
        }
        b = new Workbook();
        s = b.addSheet("S");
        s.setCellValue(0, 0, text.toString());
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withWrap(true));
        assertTrue(SheetPdfExport.toPdf(b).getPageCount() > 1);
    }

    @Test
    void textPutAtTheTopOfARowIsThere() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(0, 0, "top");
        s.setRowHeight(0, 20);
        String middle = textCommands(b);
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withVerticalAlignment(CellStyle.VALIGN_TOP));
        assertFalse(middle.equals(textCommands(b)), middle);
    }

    // where the text of a page is put, and nothing of the file that differs from save to save
    private static String textCommands(Workbook b) throws IOException {
        String all = content(SheetPdfExport.toPdf(b));
        int from = all.indexOf("BT");
        assertTrue(from > 0, all);
        return all.substring(from, all.indexOf("ET", from));
    }

    @Test
    void aLetterUnderAnotherIsWhole() {
        assertEquals(java.util.Arrays.asList("a", "e\u0301", "\ud83d\ude00"), Values.letters("ae\u0301\ud83d\ude00"));
    }

    @Test
    void choicesOfAnOdsListStayWhatTheyAre() throws IOException {
        String cond = "of:cell-content-is-in-list(\"Smith, John\";\"5\"\"\")";
        DataValidation d = OdsWriter.parseValidation(cond);
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setDataValidations(java.util.Arrays.asList(d));
        assertEquals(java.util.Arrays.asList("Smith, John", "5\""), s.getValidationChoices(0, 0));
        assertEquals(cond, OdsWriter.condition(d));
        // said in no Excel list, so the rule is left out and refuses nothing
        assertTrue(Workbook.read(new ByteArrayInputStream(written(b, Workbook.Format.XLSX)), Workbook.Format.XLSX)
                .getSheet(0).getDataValidations().isEmpty());
        cond = "of:cell-content-is-in-list(\"A1:A2\")";
        d = OdsWriter.parseValidation(cond);
        assertFalse(d.isRangeSource());
        assertEquals(java.util.Arrays.asList("A1:A2"), d.getInlineChoices());
        assertEquals(cond, OdsWriter.condition(d));
        s.setDataValidations(java.util.Arrays.asList(DataValidation.list(0, 0, 0, 0, "5\",6\"")));
        byte[] file = written(b, Workbook.Format.XLSX);
        assertTrue(new String(part(file, "xl/worksheets/sheet1.xml"), "UTF-8").replace("&quot;", "\"").indexOf("\"5\"\",6\"\"\"") > 0);
        assertEquals(java.util.Arrays.asList("5\"", "6\""), Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX)
                .getSheet(0).getValidationChoices(0, 0));
    }

    private static byte[] written(Workbook b, Workbook.Format format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.write(out, format);
        return out.toByteArray();
    }

    @Test
    void theSpacesOfOdsCommentsCount() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            rows.append("<table:table-row>").append(ONE).append("><office:annotation><text:p><text:s text:c=\"1000000\"/>")
                    .append("</text:p></office:annotation></table:table-cell></table:table-row>");
        }
        long was = Workbook.getCellLimit();
        Workbook.setCellLimit(100000);
        try {
            assertThrows(IOException.class, () -> ods("", false, rows.toString()));
        } finally {
            Workbook.setCellLimit(was);
        }
    }

    @Test
    void aFormulaTagMayHaveSpaceAtItsEnd() {
        SheetChart c = new SheetChart(SheetChart.COLUMN, 4, 1, 8, 1);
        c.xlsxSource = "<c:chartSpace><c:f >S!$B$5:$B$9</c:f><c:f/></c:chartSpace>";
        SheetChart moved = c.shifted("S", true, 0, 1);
        assertTrue(moved.xlsxSource.indexOf("$B$6:$B$10") >= 0, moved.xlsxSource);
    }

    @Test
    void aRelationNamesItsPartEscaped() {
        Map<String, String> renamed = new HashMap<String, String>();
        renamed.put("xl/media/a&b.png", "xl/media/c&d9001.png");
        assertEquals("<R Target=\"../media/c&amp;d9001.png\"/><R Target=\"x&amp;y\"/>",
                XlsxWriter.retargeted("<R Target=\"../media/a&amp;b.png\"/><R Target=\"x&amp;y\"/>", "xl/drawings/", renamed));
    }

    @Test
    void theLastXlsFormulaNeedsNoText() throws IOException {
        int[] formula = new int[22 + 4];
        formula[6] = 0;
        formula[12] = 0xff;
        formula[13] = 0xff;
        formula[20] = 4;
        System.arraycopy(new int[] {0x17, 1, 0, 'x'}, 0, formula, 22, 4);
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        record(f, 6, formula);
        Workbook b = xlsOf(f, null, null);
        assertEquals("=\"x\"", b.getSheet(0).getCellFormula(0, 0));
        assertEquals("x", b.getSheet(0).getCellValue(0, 0));
    }

    @Test
    void xlsBuiltInFormatsNeedNoRecord() throws IOException {
        int[] number = new int[14];
        long bits = Double.doubleToLongBits(1.5);
        for (int i = 0; i < 8; i++) {
            number[6 + i] = (int) (bits >>> (8 * i)) & 0xff;
        }
        ByteArrayOutputStream cell = new ByteArrayOutputStream();
        record(cell, 0x203, number);
        ByteArrayOutputStream xf = new ByteArrayOutputStream();
        int[] look = new int[20];
        look[2] = 46;
        record(xf, 0xe0, look);
        Sheet s = xlsOf(cell, xf, null).getSheet(0);
        assertEquals("[h]:mm:ss", s.getCellFormat(0, 0));
        assertEquals("36:00:00", s.getCellText(0, 0));
    }

    // a chart whose categories are to the right of its values, or whose series are in another
    // order, is kept as it is written: nothing here could say so
    @Test
    void aChartWithItsColumnsInAnotherOrderIsKeptAsWritten() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 3; c++) {
                s.setCellValue(r, c, Double.valueOf(r * c + 1));
            }
        }
        s.setCharts(java.util.Arrays.asList(new SheetChart(SheetChart.COLUMN, 0, 0, 3, 2)));
        byte[] file = written(b, Workbook.Format.XLSX);
        assertNull(Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX).getSheet(0).getCharts().get(0).xlsxSource);
        Map<String, String> parts = new java.util.LinkedHashMap<String, String>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                parts.put(e.getName(), new String(part(file, e.getName()), "UTF-8"));
            }
        }
        String chart = parts.get("xl/charts/chart1.xml");
        for (String[] swap : new String[][] {{"$B$", "$C$"}, {"$A$", "$C$"}}) {
            String other = chart.replace(swap[0], "$?$").replace(swap[1], swap[0]).replace("$?$", swap[1]);
            assertFalse(other.equals(chart));
            parts.put("xl/charts/chart1.xml", other);
            java.util.List<String> all = new java.util.ArrayList<String>();
            for (Map.Entry<String, String> e : parts.entrySet()) {
                all.add(e.getKey());
                all.add(e.getValue());
            }
            SheetChart read = Workbook.read(new ByteArrayInputStream(zip(all.toArray(new String[0]))), Workbook.Format.XLSX)
                    .getSheet(0).getCharts().get(0);
            assertNotNull(read.xlsxSource, swap[0] + swap[1]);
        }
    }

    @Test
    void aPageWithNoRoomIsRefused() {
        Workbook b = new Workbook();
        b.addSheet("S").setCellValue(0, 0, "x");
        final Workbook book = b;
        assertThrows(IllegalArgumentException.class, () -> SheetPdfExport.toPdf(new Workbook(),
                new com.codename1.pdf.PdfPageSize(60, 100)), "with nothing on it too");
        for (float[] size : new float[][] {{60, 100}, {100, 60}, {72, 200}}) {
            assertThrows(IllegalArgumentException.class, () -> SheetPdfExport.toPdf(book,
                    new SheetPdfExport.Options().size(new com.codename1.pdf.PdfPageSize(size[0], size[1]))));
        }
        assertThrows(IllegalArgumentException.class, () -> SheetPdfExport.toPdf(book, new SheetPdfExport.Options().headings(true)
                .size(new com.codename1.pdf.PdfPageSize(80, 200))));
        assertEquals(1, SheetPdfExport.toPdf(book, new com.codename1.pdf.PdfPageSize(200, 200)).getPageCount());
    }

    @Test
    void spacesOfAChoiceInAnExcelList() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setDataValidations(java.util.Arrays.asList(DataValidation.list(0, 0, 0, 0, "={\"a\",\" b \",\"\"}"),
                DataValidation.list(1, 0, 1, 0, "={\"   \"}"), DataValidation.list(2, 0, 2, 0, "={\"\"}")));
        Sheet read = Workbook.read(new ByteArrayInputStream(written(b, Workbook.Format.XLSX)), Workbook.Format.XLSX).getSheet(0);
        assertEquals(1, read.getDataValidations().size());
        assertEquals(java.util.Arrays.asList("a", "b"), read.getValidationChoices(0, 0));
        assertNull(read.refusal(0, 0, " b "));
        assertNull(read.refusal(1, 0, "   "));
    }

    @Test
    void theFirstExportHasWhatAFormulaFills() throws IOException {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellFormula(0, 0, "SEQUENCE(100)");
        int first = SheetPdfExport.toPdf(b).getPageCount();
        assertTrue(first > 1);
        assertEquals(first, SheetPdfExport.toPdf(b).getPageCount());
        s.setCellFormula(0, 1, "SEQUENCE(200,3)");
        assertEquals(200, s.getUsedRowCount());
        assertEquals(4, s.getUsedColumnCount());
        for (Workbook.Format format : new Workbook.Format[] {Workbook.Format.CSV, Workbook.Format.XLSX, Workbook.Format.ODS}) {
            b = new Workbook();
            b.addSheet("S").setCellFormula(0, 0, "SEQUENCE(100)");
            Sheet read = Workbook.read(new ByteArrayInputStream(written(b, format)), format).getSheet(0);
            assertEquals(Double.valueOf(100), read.getCellValue(99, 0), format.toString());
        }
    }

    // the width is the file's, and a page is made for every part of it
    @Test
    void aColumnIsOnlySoWide() {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellValue(0, 0, "x");
        s.setColumnWidth(0, 1e40);
        assertEquals(1000, s.getColumnWidth(0), 0);
        assertEquals(11, SheetPdfExport.toPdf(b).getPageCount());
    }

    // what one formula fills decides how many cells another fills, whichever was entered first
    @Test
    void anExportHasWhatAFormulaFillsAfterAnother() {
        Workbook b = new Workbook();
        Sheet s = b.addSheet("S");
        s.setCellFormula(0, 0, "SEQUENCE(IF(B50=0,1,200))");
        s.setCellFormula(0, 1, "SEQUENCE(IF(C50=0,1,100))");
        s.setCellFormula(0, 2, "SEQUENCE(60)");
        int first = SheetPdfExport.toPdf(b).getPageCount();
        assertEquals(200, s.getUsedRowCount());
        assertEquals(first, SheetPdfExport.toPdf(b).getPageCount());
        b = new Workbook();
        s = b.addSheet("S");
        s.setCellFormula(0, 0, "SEQUENCE(IF(B2=0,1,200))");
        s.setCellFormula(0, 1, "SEQUENCE(IF(A2=0,2,1))");
        assertTrue(s.getUsedRowCount() > 0, "two that undo each other end");
    }
}
