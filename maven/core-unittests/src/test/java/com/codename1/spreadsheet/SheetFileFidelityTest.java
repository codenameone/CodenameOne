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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a file says and a save has to say again. Every part written here is also parsed with
/// its namespaces, which an undeclared prefix fails.
class SheetFileFidelityTest {
    private static final String M = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String DRAWN = "xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" "
            + "xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" "
            + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String CELL = "<sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row></sheetData>";

    private final Map<String, String> parts = new LinkedHashMap<String, String>();

    private static String rels(String... typesAndTargets) {
        StringBuilder b = new StringBuilder(
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        for (int i = 0; i < typesAndTargets.length; i += 2) {
            b.append("<Relationship Id=\"rId").append(i / 2 + 1).append("\" Type=\"x/").append(typesAndTargets[i])
                    .append("\" Target=\"").append(typesAndTargets[i + 1]).append("\"/>");
        }
        return b.append("</Relationships>").toString();
    }

    private Workbook xlsx(String sheets, String namespaces, String body) throws IOException {
        parts.put("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>");
        parts.put("xl/workbook.xml", "<workbook " + M + "><sheets>" + sheets + "</sheets></workbook>");
        parts.put("xl/_rels/workbook.xml.rels", rels("worksheet", "worksheets/sheet1.xml", "worksheet",
                "worksheets/sheet2.xml"));
        parts.put("xl/worksheets/sheet1.xml", "<worksheet " + M + namespaces + ">" + body + "</worksheet>");
        parts.put("xl/worksheets/sheet2.xml", "<worksheet " + M + ">" + CELL + "</worksheet>");
        return Workbook.read(new ByteArrayInputStream(SheetChartXlsxTest.zip(parts)), Workbook.Format.XLSX);
    }

    private Workbook xlsx(String body) throws IOException {
        return xlsx("<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/>", "", body);
    }

    private static Map<String, String> written(Workbook book, Workbook.Format format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        Map<String, String> all = SheetChartXlsxTest.parts(out.toByteArray());
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (e.getKey().endsWith(".xml") || e.getKey().endsWith(".rels")) {
                f.newDocumentBuilder().parse(new ByteArrayInputStream(e.getValue().getBytes("UTF-8")));
            }
        }
        return all;
    }

    private static Workbook again(Workbook book, Workbook.Format format) throws Exception {
        written(book, format);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), format);
    }

    private static String sheet(Workbook book, int n) throws Exception {
        return written(book, Workbook.Format.XLSX).get("xl/worksheets/sheet" + n + ".xml");
    }

    private static void has(String text, String part) {
        assertTrue(part.contains(text), text + " is not in " + part);
    }

    @Test
    void aSheetWithOnlyATableIsWellFormed() throws Exception {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue("A1", "Name");
        s.setTables(Collections.singletonList(new TableDefinition("T", 0, 0, 2, 0)));
        assertEquals(1, again(book, Workbook.Format.XLSX).getSheet(0).getTables().size());
    }

    @Test
    void markupKeptAsWrittenDeclaresItsPrefixes() throws Exception {
        String ns = " xmlns:xr=\"http://schemas.microsoft.com/office/spreadsheetml/2014/revision\""
                + " xmlns:x14=\"http://schemas.microsoft.com/office/spreadsheetml/2009/9/main\"";
        Workbook book = xlsx("<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/>", ns, CELL
                + "<conditionalFormatting sqref=\"A1:A9\"><cfRule type=\"dataBar\" priority=\"1\"><dataBar>"
                + "<cfvo type=\"min\"/><cfvo type=\"max\"/><color rgb=\"FF638EC6\"/></dataBar><extLst>"
                + "<ext uri=\"{B025F937-C7B1-47D3-B67F-A62EFF666E3E}\"><x14:id>{1}</x14:id></ext></extLst></cfRule>"
                + "</conditionalFormatting><dataValidations count=\"1\"><dataValidation type=\"list\" sqref=\"B1\""
                + " xr:uid=\"{2}\" prompt=\"Pick: one\"><formula1>\"a,b\"</formula1></dataValidation></dataValidations>");
        String s = sheet(book, 1);
        has("<x14:id>{1}</x14:id>", s);
        has("prompt=\"Pick: one\"", s);
        assertFalse(s.contains("xr:uid"), s);
    }

    private Workbook chart(String categories, String values) throws IOException {
        parts.put("xl/worksheets/_rels/sheet1.xml.rels", rels("drawing", "../drawings/drawing1.xml"));
        parts.put("xl/drawings/_rels/drawing1.xml.rels", rels("chart", "../charts/chart1.xml"));
        parts.put("xl/drawings/drawing1.xml", "<xdr:wsDr " + DRAWN + "><xdr:twoCellAnchor><xdr:from><xdr:col>1</xdr:col>"
                + "<xdr:row>1</xdr:row></xdr:from><xdr:to><xdr:col>5</xdr:col><xdr:row>9</xdr:row></xdr:to>"
                + "<xdr:graphicFrame><a:graphic><a:graphicData><c:chart r:id=\"rId1\"/></a:graphicData></a:graphic>"
                + "</xdr:graphicFrame></xdr:twoCellAnchor></xdr:wsDr>");
        parts.put("xl/charts/chart1.xml", "<c:chartSpace " + DRAWN.replaceAll(" xmlns:r=.*", "")
                + "><c:chart><c:plotArea><c:barChart><c:barDir val=\"col\"/><c:ser><c:idx val=\"0\"/><c:order val=\"0\"/>"
                + "<c:cat><c:strRef><c:f>" + categories + "</c:f></c:strRef></c:cat><c:val><c:numRef><c:f>" + values
                + "</c:f></c:numRef></c:val></c:ser></c:barChart></c:plotArea></c:chart></c:chartSpace>");
        return xlsx("<sheet name=\"Dash\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"Data\" sheetId=\"2\" r:id=\"rId2\"/>",
                "", CELL + "<drawing r:id=\"rId1\"/>");
    }

    @Test
    void aChartKeepsReadingTheSheetItsDataIsOn() throws Exception {
        Workbook book = chart("Data!$A$2:$A$5", "Data!$B$2:$B$5");
        SheetChart c = book.getSheet(0).getCharts().get(0);
        assertEquals("Data", c.getDataSheet());
        has("'Data'!$B$2:$B$5", written(book, Workbook.Format.XLSX).get("xl/charts/chart1.xml"));
        book.getHistory();
        book.getSheet("Data").insertRows(0, 2);
        c = book.getSheet(0).getCharts().get(0);
        assertEquals(3, c.getFirstRow());
        assertEquals(1, c.getRow());
        book.getHistory().undo();
        assertEquals(1, book.getSheet(0).getCharts().get(0).getFirstRow());
        book.renameSheet(1, "It's");
        assertEquals("It's", again(book, Workbook.Format.XLSX).getSheet(0).getCharts().get(0).getDataSheet());
        // rows put into the chart's own sheet move the chart and not its data
        book.getSheet(0).insertRows(0, 1);
        c = book.getSheet(0).getCharts().get(0);
        assertEquals(2, c.getRow());
        assertEquals(1, c.getFirstRow());
    }

    @Test
    void aChartOfSeparateColumnsKeepsThem() throws Exception {
        Workbook book = chart("Data!$A$2:$A$5", "Data!$D$2:$D$5");
        has("<c:f>Data!$D$2:$D$5</c:f>", written(book, Workbook.Format.XLSX).get("xl/charts/chart1.xml"));
        book.getSheet("Data").insertColumns(1, 1);
        book.renameSheet(1, "My data");
        String s = written(book, Workbook.Format.XLSX).get("xl/charts/chart1.xml");
        has("<c:f>'My data'!$A$2:$A$5</c:f>", s);
        has("<c:f>'My data'!$E$2:$E$5</c:f>", s);
    }

    @Test
    void aChartOfTwoSheetsFollowsBoth() throws Exception {
        Workbook book = chart("Dash!$A$2:$A$5", "Data!$D$2:$D$5");
        book.getSheet("Data").insertRows(0, 3);
        has("<c:f>Data!$D$5:$D$8</c:f>", written(book, Workbook.Format.XLSX).get("xl/charts/chart1.xml"));
        book.getSheet("Dash").removeRows(1, 4);
        SheetChart c = book.getSheet("Dash").getCharts().get(0);
        assertEquals("Data", c.getDataSheet());
        assertEquals(4, c.getFirstRow());
        book.getSheet("Data").removeRows(4, 4);
        assertTrue(book.getSheet("Dash").getCharts().isEmpty());
    }

    @Test
    void aChartNamingAPictureIsNotKeptWithoutIt() throws Exception {
        chart("Data!$A$2:$A$5", "Data!$D$2:$D$5");
        parts.put("xl/charts/chart1.xml", parts.get("xl/charts/chart1.xml").replace("</c:ser>",
                "<a:blip xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:embed=\"rId1\"/></c:ser>"));
        Workbook book = Workbook.read(new ByteArrayInputStream(SheetChartXlsxTest.zip(parts)), Workbook.Format.XLSX);
        assertFalse(written(book, Workbook.Format.XLSX).get("xl/charts/chart1.xml").contains("r:embed"));
    }

    @Test
    void hiddenToTheEndStaysShortToWrite() throws Exception {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.loadHidden(true, 3, 1048575);
        s.removeRows(1, 1);
        assertTrue(s.isRowHidden(1048575));
        assertTrue(sheet(book, 1).length() < 2000);
        Sheet one = book.addSheet("T");
        one.setRowHidden(1048575, true);
        assertTrue(sheet(book, 2).length() < 2000);
    }

    @Test
    void aSplitWindowInTwipsIsNoCount() throws Exception {
        Workbook book = xlsx("<sheetViews><sheetView workbookViewId=\"0\"><pane xSplit=\"18000\" ySplit=\"1830.5\""
                + " topLeftCell=\"B2\"/></sheetView></sheetViews>" + CELL);
        assertEquals(0, book.getSheet(0).getFrozenColumns());
        has("xSplit=\"18000\"", sheet(book, 1));
    }

    @Test
    void rulesTimesRangesIsBounded() throws Exception {
        StringBuilder b = new StringBuilder(CELL).append("<conditionalFormatting sqref=\"");
        for (int i = 1; i <= 20000; i++) {
            b.append('A').append(i).append(' ');
        }
        b.append("\">");
        for (int i = 0; i < 100; i++) {
            b.append("<cfRule type=\"cellIs\" priority=\"1\" operator=\"equal\"><formula>1</formula></cfRule>");
        }
        final String body = b.append("</conditionalFormatting>").toString();
        assertThrows(IOException.class, new Executable() {
            public void execute() throws Throwable {
                xlsx(body);
            }
        });
    }

    @Test
    void aHiddenSheetStaysHidden() throws Exception {
        Workbook book = xlsx("<sheet name=\"S\" sheetId=\"1\" state=\"hidden\" r:id=\"rId1\"/>"
                + "<sheet name=\"T\" sheetId=\"2\" r:id=\"rId2\"/>", "", CELL);
        String w = written(book, Workbook.Format.XLSX).get("xl/workbook.xml");
        has("name=\"S\" sheetId=\"1\" state=\"hidden\"", w);
        has("activeTab=\"1\"", w);
        Workbook ods = again(book, Workbook.Format.ODS);
        assertEquals("hidden", ods.getSheet(0).fileState);
        assertNull(ods.getSheet(1).fileState);
        book.removeSheet(1);
        assertFalse(written(book, Workbook.Format.XLSX).get("xl/workbook.xml").contains("state="));
    }

    @Test
    void everyRowAndColumnFromHereOnStaysHidden() throws Exception {
        Workbook book = xlsx("<sheetFormatPr defaultRowHeight=\"15\" zeroHeight=\"1\"/><cols><col min=\"4\" max=\"16384\""
                + " width=\"9\" hidden=\"1\"/></cols><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row><row r=\"2\"/>"
                + "<row r=\"5\"/></sheetData>");
        for (Workbook.Format f : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            Sheet s = again(book, f).getSheet(0);
            assertFalse(s.isColumnHidden(2));
            assertTrue(s.isColumnHidden(3) && s.isColumnHidden(16383));
            assertFalse(s.isRowHidden(0) || s.isRowHidden(1) || s.isRowHidden(4));
            assertTrue(s.isRowHidden(2) && s.isRowHidden(3) && s.isRowHidden(5) && s.isRowHidden(1048575));
        }
        Sheet s = book.getSheet(0);
        s.insertRows(3, 1);
        assertTrue(s.isRowHidden(2) && !s.isRowHidden(3) && s.isRowHidden(4) && !s.isRowHidden(5));
        s.removeRows(3, 1);
        s.setRowHidden(900, false);
        assertFalse(s.isRowHidden(900));
        assertTrue(s.isRowHidden(899) && s.isRowHidden(901) && s.isRowHidden(2) && !s.isRowHidden(4));
    }

    @Test
    void odsRulesCoverTheCellsThatNameThem() throws Exception {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        book.addSheet("Other");
        s.setCellValue("C3", Double.valueOf(7));
        java.util.ArrayList<DataValidation> rules = new java.util.ArrayList<DataValidation>();
        rules.add(DataValidation.list(0, 0, 1048575, 0, "a,b"));
        rules.add(DataValidation.list(4, 1, 1048575, 16383, "=Other!$A$1:$A$3"));
        rules.add(DataValidation.list(0, 3, 1, 3, "=D9:E9"));
        s.setDataValidations(rules);
        assertEquals(rules, again(book, Workbook.Format.ODS).getSheet(0).getDataValidations());
    }

    @Test
    void odsBoundsAreWrittenAsLibreOfficeReadsThem() {
        assertEquals("of:cell-content-is-whole-number() and cell-content-is-between(1,9)",
                OdsWriter.condition(DataValidation.between(DataValidation.WHOLE, 0, 0, 0, 0, 1, 9)));
        assertEquals("of:cell-content-text-length-is-between(1,9)",
                OdsWriter.condition(DataValidation.between(DataValidation.TEXT_LENGTH, 0, 0, 0, 0, 1, 9)));
    }

    @Test
    void odsCellsApartWithOneRuleAreNotABox() throws Exception {
        String cell = "<table:table-cell table:content-validation-name=\"v\"/>";
        String ns = "";
        for (String n : new String[] {"office", "table", "text"}) {
            ns += " xmlns:" + n + "=\"urn:oasis:names:tc:opendocument:xmlns:" + n + ":1.0\"";
        }
        parts.put("mimetype", "application/vnd.oasis.opendocument.spreadsheet");
        parts.put("content.xml", "<office:document-content" + ns + "><office:body><office:spreadsheet>"
                + "<table:content-validations><table:content-validation table:name=\"v\" table:condition=\""
                + "of:cell-content-is-in-list([$Other.$A$1:.$A$3])\"/></table:content-validations>"
                + "<table:table table:name=\"S\"><table:table-row table:number-rows-repeated=\"100\">" + cell + cell
                + "</table:table-row><table:table-row><table:table-cell/><table:table-cell/>" + cell
                + "</table:table-row></table:table><table:table table:name=\"Other\"/></office:spreadsheet></office:body>"
                + "</office:document-content>");
        Sheet s = Workbook.read(new ByteArrayInputStream(SheetChartXlsxTest.zip(parts)), Workbook.Format.ODS).getSheet(0);
        assertEquals(2, s.getDataValidations().size());
        DataValidation d = s.getDataValidations().get(0);
        assertEquals(99, d.getLastRow());
        assertEquals(1, d.getLastColumn());
        assertEquals("=Other!$A$1:$A$3", d.getSource());
        assertEquals(2, s.getDataValidations().get(1).getFirstColumn());
    }

    @Test
    void aListRuleKeepsItsFormula() throws Exception {
        for (String f : new String[] {"Colors", "$D$1", "INDIRECT($A$1)", "Other!$A$1:$A$3"}) {
            Workbook book = xlsx(CELL + "<dataValidations count=\"1\"><dataValidation type=\"list\" sqref=\"B1 C5\">"
                    + "<formula1>" + f + "</formula1></dataValidation></dataValidations>");
            DataValidation d = book.getSheet(0).getDataValidations().get(0);
            assertTrue(d.isRangeSource(), f);
            java.util.List<DataValidation> l = book.getSheet(0).getDataValidations();
            l.set(0, d.withMessage("No"));
            book.getSheet(0).setDataValidations(l);
            has("<formula1>" + f + "</formula1>", sheet(book, 1));
        }
    }

    @Test
    void aTableKeepsItsTotalsFormulasAndFilter() throws Exception {
        parts.put("xl/worksheets/_rels/sheet1.xml.rels", rels("table", "../tables/table1.xml"));
        parts.put("xl/tables/table1.xml", "<table " + M + " id=\"1\" name=\"T1\" displayName=\"T1\" ref=\"A1:B3\""
                + " totalsRowCount=\"1\"><autoFilter ref=\"A1:B2\"><filterColumn colId=\"1\"><filters><filter val=\"5\"/>"
                + "</filters></filterColumn></autoFilter><tableColumns count=\"2\"><tableColumn id=\"1\" name=\"N\""
                + " totalsRowLabel=\"Total\"/><tableColumn id=\"2\" name=\"V\" totalsRowFunction=\"sum\">"
                + "<calculatedColumnFormula>T1[[#This Row],[N]]&amp;\"x\"</calculatedColumnFormula></tableColumn>"
                + "</tableColumns></table>");
        Workbook book = xlsx("<sheetData><row r=\"1\"><c r=\"A1\" t=\"str\"><v>N</v></c><c r=\"B1\" t=\"str\"><v>V</v></c>"
                + "</row></sheetData><tableParts count=\"1\"><tablePart r:id=\"rId1\"/></tableParts>");
        String t = written(book, Workbook.Format.XLSX).get("xl/tables/table1.xml");
        has("totalsRowCount=\"1\"", t);
        has("<autoFilter ref=\"A1:B2\"><filterColumn colId=\"1\"><filters>", t);
        has("totalsRowLabel=\"Total\"", t);
        has("totalsRowFunction=\"sum\"", t);
        has("<calculatedColumnFormula>T1[[#This Row],[N]]&amp;&quot;x&quot;</calculatedColumnFormula>", t);
        book.getSheet(0).insertColumns(1, 1);
        book.getSheet(0).insertRows(1, 1);
        t = written(book, Workbook.Format.XLSX).get("xl/tables/table1.xml");
        has("<autoFilter ref=\"A1:C3\"><filterColumn colId=\"2\">", t);
        book.getSheet(0).removeRows(3, 1);
        assertFalse(written(book, Workbook.Format.XLSX).get("xl/tables/table1.xml").contains("totalsRowCount"));
    }

    @Test
    void aPictureKeepsItsType() throws Exception {
        String[] names = {"a.emf", "a.wmf", "a.bmp", "a.tif", "a.TIFF", "a.png"};
        String[] types = {"image/x-emf", "image/x-wmf", "image/bmp", "image/tiff", "image/tiff", "image/png"};
        for (int i = 0; i < names.length; i++) {
            assertEquals(types[i], XlsxWriter.imageMime(names[i]));
        }
        Workbook book = new Workbook();
        book.addSheet("S").addPicture(new SheetPicture(new byte[] {1, 2}, "image/x-emf", 1, 1, 2, 2));
        Map<String, String> all = written(book, Workbook.Format.XLSX);
        assertTrue(all.containsKey("xl/media/image1.emf"), all.keySet().toString());
        has("Extension=\"emf\" ContentType=\"image/x-emf\"", all.get("[Content_Types].xml"));
    }

    private static void record(ByteArrayOutputStream out, int type, int... body) {
        out.write(type & 0xFF);
        out.write(type >> 8);
        out.write(body.length);
        out.write(0);
        for (int b : body) {
            out.write(b);
        }
    }

    @Test
    void xlsKeepsTheTextOfAFormulaItCannotReadAndHiddenSheets() throws Exception {
        ByteArrayOutputStream g = new ByteArrayOutputStream();
        int[] bof = {0, 6, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        record(g, 0x809, bof);
        int first = g.size() + 2 * 14 + 4;
        record(g, 0x85, first, 0, 0, 0, 0, 0, 2, 0, 'S', '1');
        int second = g.size();
        record(g, 0x85, 0, 0, 0, 0, 2, 0, 2, 0, 'S', '2');
        record(g, 0x0A);
        bof[2] = 0x10;
        assertEquals(first, g.size());
        record(g, 0x809, bof);
        // a cell of a shared formula (ptgExp) whose value is the text of the record after it
        record(g, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 0, 0, 0, 0, 0, 0, 5, 0, 1, 0, 0, 0, 0);
        record(g, 0x4BC, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0);
        record(g, 0x207, 2, 0, 0, 'h', 'i');
        record(g, 0x0A);
        int at = g.size();
        record(g, 0x809, bof);
        // rows are hidden unless they say otherwise, and the third does
        record(g, 0x225, 2, 0, 44, 1);
        record(g, 0x208, 2, 0, 0, 0, 1, 0, 44, 1, 0, 0, 0, 0, 0, 0, 0, 0);
        record(g, 0x0A);
        byte[] data = g.toByteArray();
        data[second + 4] = (byte) at;
        data[second + 5] = (byte) (at >> 8);
        Map<String, byte[]> streams = new HashMap<String, byte[]>();
        streams.put("Workbook", data);
        Workbook book = Workbook.read(new ByteArrayInputStream(CompoundFileWriter.write(streams)), Workbook.Format.XLS);
        assertEquals("hi", book.getSheet(0).getCellValue(0, 0));
        assertNull(book.getSheet(0).fileState);
        assertEquals("veryHidden", book.getSheet(1).fileState);
        assertTrue(book.getSheet(1).isRowHidden(1) && book.getSheet(1).isRowHidden(1048575));
        assertFalse(book.getSheet(1).isRowHidden(2) || book.getSheet(0).isRowHidden(1));
    }

    // the stream of a workbook "protected for changes" with Office's 40 bit RC4, which encrypts
    // it with a password every reader knows
    private static byte[] protectedForChanges(byte[] plain, int from) throws Exception {
        java.security.MessageDigest md5 = java.security.MessageDigest.getInstance("MD5");
        byte[] h = md5.digest("VelvetSweatshop".getBytes("UTF-16LE"));
        for (int i = 0; i < 16; i++) {
            md5.update(h, 0, 5);
            md5.update(new byte[16]);
        }
        byte[] base = md5.digest();
        md5.update(base, 0, 5);
        byte[] key = md5.digest(new byte[4]);
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RC4");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "RC4"));
        byte[] check = new byte[32];
        System.arraycopy(md5.digest(new byte[16]), 0, check, 16, 16);
        check = c.update(check);
        byte[] out = plain.clone();
        int filepass = 20 + 4;
        out[filepass] = 1;
        out[filepass + 2] = 1;
        out[filepass + 4] = 1;
        System.arraycopy(check, 0, out, filepass + 22, 32);
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "RC4"));
        byte[] stream = c.update(new byte[1024]);
        for (int at = from; at < plain.length;) {
            int type = plain[at] & 0xFF | (plain[at + 1] & 0xFF) << 8;
            int len = plain[at + 2] & 0xFF;
            for (int i = type == 0x85 ? 4 : 0; i < len && type != 0x809; i++) {
                out[at + 4 + i] ^= stream[at + 4 + i];
            }
            at += 4 + len;
        }
        return out;
    }

    @Test
    void xlsProtectedForChangesOnlyAsksForNoPassword() throws Exception {
        ByteArrayOutputStream g = new ByteArrayOutputStream();
        int[] bof = {0, 6, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        record(g, 0x809, bof);
        record(g, 0x2F, new int[54]);
        int from = g.size();
        record(g, 0x85, from + 14 + 4, 0, 0, 0, 0, 0, 2, 0, 'S', '1');
        record(g, 0x0A);
        bof[2] = 0x10;
        record(g, 0x809, bof);
        record(g, 0x205, 2, 0, 0, 0, 0, 0, 1, 0);
        record(g, 0x0A);
        Map<String, byte[]> streams = new HashMap<String, byte[]>();
        byte[] data = protectedForChanges(g.toByteArray(), from);
        streams.put("Workbook", data);
        final byte[] file = CompoundFileWriter.write(streams);
        assertEquals(Boolean.TRUE, Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLS).getSheet(0)
                .getCellValue(2, 0));
        // one with a password of its own still asks for it
        data[24 + 22] ^= 1;
        final byte[] locked = CompoundFileWriter.write(streams);
        com.codename1.io.EncryptedFileException e = assertThrows(com.codename1.io.EncryptedFileException.class,
                new Executable() {
                    public void execute() throws Throwable {
                        Workbook.read(new ByteArrayInputStream(locked), Workbook.Format.XLS);
                    }
                });
        assertFalse(e.isWrongPassword());
    }
}
