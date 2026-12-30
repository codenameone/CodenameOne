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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Chart sheets, prefixed data validations and custom table styles, which an XLSX save
/// carries as the source wrote them.
class XlsxChartSheetTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String CT = "application/vnd.openxmlformats-officedocument.";
    private static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";

    private static byte[] chartBook() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/chartsheets/sheet1.xml\" ContentType=\"" + CT + "spreadsheetml.chartsheet+xml\"/>"
                + "<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"" + CT + "drawing+xml\"/>"
                + "<Override PartName=\"/xl/charts/chart1.xml\" ContentType=\"" + CT + "drawingml.chart+xml\"/></Types>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets>"
                + "<sheet name=\"Data\" sheetId=\"1\" r:id=\"rId1\"/>"
                + "<sheet name=\"Graph\" sheetId=\"2\" state=\"hidden\" r:id=\"rId2\"/>"
                + "<sheet name=\"Tail\" sheetId=\"3\" r:id=\"rId3\"/></sheets>"
                + "<definedNames><definedName name=\"_xlnm.Print_Area\" localSheetId=\"2\">Tail!$A$1:$B$2</definedName>"
                + "</definedNames></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"" + REL
                + "/chartsheet\" Target=\"chartsheets/sheet1.xml\"/><Relationship Id=\"rId3\" Type=\"" + REL
                + "/worksheet\" Target=\"worksheets/sheet2.xml\"/></Relationships>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\"><c r=\"A1\"><v>4</v></c>"
                + "</row></sheetData></worksheet>");
        put(zip, "xl/worksheets/sheet2.xml", "<worksheet " + NS + "><sheetData/></worksheet>");
        put(zip, "xl/chartsheets/sheet1.xml", "<chartsheet " + NS + " xmlns:r=\"" + REL + "\"><drawing r:id=\"rId1\"/>"
                + "</chartsheet>");
        put(zip, "xl/chartsheets/_rels/sheet1.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/drawing\" Target=\"../drawings/drawing1.xml\"/></Relationships>");
        put(zip, "xl/drawings/drawing1.xml", "<xdr:wsDr xmlns:xdr=\"x\"><xdr:absoluteAnchor/></xdr:wsDr>");
        put(zip, "xl/drawings/_rels/drawing1.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/chart\" Target=\"../charts/chart1.xml\"/></Relationships>");
        put(zip, "xl/charts/chart1.xml", "<c:chartSpace xmlns:c=\"c\"><c:f>'Data'!$A$1</c:f></c:chartSpace>");
        zip.close();
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body.getBytes("UTF-8"));
        zip.closeEntry();
    }

    private static String part(byte[] file, String name) throws IOException {
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file));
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
        return null;
    }

    private static String drawing(byte[] file) throws IOException {
        for (int i = 1; i < 5; i++) {
            String d = part(file, "xl/drawings/drawing" + i + ".xml");
            if (d != null) {
                return d;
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
    void chartSheetKeepsItsPlaceAndParts() throws IOException {
        byte[] out = write(read(chartBook()));
        String wb = part(out, "xl/workbook.xml");
        assertTrue(wb.indexOf("name=\"Data\"") < wb.indexOf("name=\"Graph\""), wb);
        assertTrue(wb.indexOf("name=\"Graph\"") < wb.indexOf("name=\"Tail\""), wb);
        assertTrue(wb.indexOf("state=\"hidden\" r:id=\"rIdCs1\"") > 0, wb);
        // the print area still names the third sheet, now that the chart sheet is written
        assertTrue(wb.indexOf("localSheetId=\"2\"") > 0, wb);
        assertTrue(part(out, "xl/_rels/workbook.xml.rels").indexOf("Target=\"chartsheets/sheet1.xml\"") > 0);
        assertNotNull(part(out, "xl/chartsheets/sheet1.xml"));
        assertTrue(part(out, "xl/chartsheets/_rels/sheet1.xml.rels").indexOf("../drawings/drawing9001.xml") > 0);
        assertTrue(part(out, "xl/drawings/_rels/drawing9001.xml.rels").indexOf("../charts/chart9001.xml") > 0);
        assertEquals("<c:chartSpace xmlns:c=\"c\"><c:f>'Data'!$A$1</c:f></c:chartSpace>",
                part(out, "xl/charts/chart9001.xml"));
        String types = part(out, "[Content_Types].xml");
        assertTrue(types.indexOf("/xl/chartsheets/sheet1.xml\" ContentType=\"" + CT + "spreadsheetml.chartsheet+xml") > 0);
        assertTrue(types.indexOf("/xl/charts/chart9001.xml\" ContentType=\"" + CT + "drawingml.chart+xml") > 0);
    }

    @Test
    void chartSheetFollowsItsWorksheetWhenMoved() throws IOException {
        Workbook book = read(chartBook());
        book.moveSheet(1, 0);
        String wb = part(write(book), "xl/workbook.xml");
        assertTrue(wb.indexOf("name=\"Graph\"") < wb.indexOf("name=\"Tail\""), wb);
        assertTrue(wb.indexOf("name=\"Tail\"") < wb.indexOf("name=\"Data\""), wb);
    }

    @Test
    void chartSheetIsDroppedWithItsWorksheetOrItsData() throws IOException {
        Workbook book = read(chartBook());
        book.removeSheet(1);
        byte[] out = write(book);
        assertTrue(part(out, "xl/workbook.xml").indexOf("Graph") < 0);
        assertNull(part(out, "xl/chartsheets/sheet1.xml"));
        assertTrue(part(out, "xl/_rels/workbook.xml.rels").indexOf("chartsheet") < 0);

        book = read(chartBook());
        book.renameSheet(0, "Other");
        out = write(book);
        // its chart would name a sheet that is gone
        assertTrue(part(out, "xl/workbook.xml").indexOf("Graph") < 0);
        assertNull(part(out, "xl/charts/chart9001.xml"));
    }

    @Test
    void formulaSheetsReadsQuotedAndPlainNames() {
        java.util.Set<String> names = new java.util.HashSet<String>();
        XlsxReader.formulaSheets("<c:f>('It''s'!$A$1,Plain!$B$2,[1]Ext!$C$3)</c:f>", names);
        assertEquals(2, names.size(), names.toString());
        assertTrue(names.contains("It's"));
        assertTrue(names.contains("Plain"));
    }

    private static byte[] oneSheet(String sheet, String styles) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets>"
                + "<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
        if (styles != null) {
            put(zip, "xl/styles.xml", styles);
        }
        put(zip, "xl/worksheets/sheet1.xml", sheet);
        zip.close();
        return bytes.toByteArray();
    }

    @Test
    void prefixedValidationKeepsItsNamespaces() throws IOException {
        String dv = "<dataValidations count=\"1\"><dataValidation type=\"list\" sqref=\"A1\"><mc:AlternateContent>"
                + "<mc:Choice Requires=\"x12ac\"><x12ac:list>1,\"2,3\"</x12ac:list></mc:Choice><mc:Fallback>"
                + "<formula1>\"1,2,3\"</formula1></mc:Fallback></mc:AlternateContent></dataValidation></dataValidations>";
        byte[] out = write(read(oneSheet("<worksheet " + NS + " xmlns:mc=\"urn:mc\" xmlns:x12ac=\"urn:ac\">"
                + "<sheetData/>" + dv + "</worksheet>", null)));
        String s = part(out, "xl/worksheets/sheet1.xml");
        assertTrue(s.indexOf("<x12ac:list>1,\"2,3\"</x12ac:list>") > 0, s);
        assertTrue(s.indexOf("<dataValidations count=\"1\" xmlns:mc=\"urn:mc\" xmlns:x12ac=\"urn:ac\">") > 0, s);
    }

    @Test
    void tableStylesAreRenumberedBesideConditionalLooks() throws IOException {
        String styles = "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/></font></fonts>"
                + "<cellXfs count=\"1\"><xf fontId=\"0\"/></cellXfs><dxfs count=\"2\">"
                + "<dxf><font><i/></font></dxf><dxf><font><b/></font></dxf></dxfs>"
                + "<tableStyles count=\"1\"><tableStyle name=\"Mine\" count=\"1\">"
                + "<tableStyleElement type=\"wholeTable\" dxfId=\"0\"/></tableStyle></tableStyles></styleSheet>";
        String sheet = "<worksheet " + NS + "><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row></sheetData>"
                + "<conditionalFormatting sqref=\"A1\"><cfRule type=\"cellIs\" dxfId=\"1\" priority=\"1\" "
                + "operator=\"greaterThan\"><formula>0</formula></cfRule></conditionalFormatting></worksheet>";
        String out = part(write(read(oneSheet(sheet, styles))), "xl/styles.xml");
        int ts = out.indexOf("<tableStyles");
        assertTrue(ts > 0, out);
        // the italic look the table style names is written, and its id points at it
        int id = out.charAt(out.indexOf("dxfId=\"", ts) + 7) - '0';
        String dxfs = out.substring(out.indexOf("<dxfs"), out.indexOf("</dxfs>"));
        int at = -1;
        for (int i = 0; i <= id; i++) {
            at = dxfs.indexOf("<dxf>", at + 1);
        }
        assertTrue(dxfs.startsWith("<dxf><font><i/></font></dxf>", at), dxfs);
    }
    @Test
    void carriedTableKeepsItsDifferentialFormatBesideConditionalLooks() throws IOException {
        String styles = "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/></font></fonts>"
                + "<cellXfs count=\"1\"><xf fontId=\"0\"/></cellXfs><dxfs count=\"2\">"
                + "<dxf><font><i/></font></dxf><dxf><font><b/></font></dxf></dxfs></styleSheet>";
        String sheet = "<worksheet " + NS + " xmlns:r=\"" + REL + "\"><sheetData><row r=\"1\">"
                + "<c r=\"A1\" t=\"inlineStr\"><is><t>H</t></is></c></row><row r=\"2\"><c r=\"A2\"><v>1</v></c></row>"
                + "</sheetData><conditionalFormatting sqref=\"A2\"><cfRule type=\"cellIs\" dxfId=\"1\" "
                + "priority=\"1\" operator=\"greaterThan\"><formula>0</formula></cfRule></conditionalFormatting>"
                + "<tableParts count=\"1\"><tablePart r:id=\"rId1\"/></tableParts></worksheet>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + CT + "spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + CT + "spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"" + CT + "spreadsheetml.styles+xml\"/>"
                + "<Override PartName=\"/xl/tables/table1.xml\" ContentType=\"" + CT
                + "spreadsheetml.table+xml\"/></Types>");
        put(zip, "_rels/.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets>"
                + "<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"" + REL
                + "/styles\" Target=\"styles.xml\"/></Relationships>");
        put(zip, "xl/styles.xml", styles);
        put(zip, "xl/worksheets/sheet1.xml", sheet);
        put(zip, "xl/worksheets/_rels/sheet1.xml.rels", RELS + "<Relationship Id=\"rId1\" Type=\"" + REL
                + "/table\" Target=\"../tables/table1.xml\"/></Relationships>");
        put(zip, "xl/tables/table1.xml", "<table " + NS + " id=\"1\" name=\"T\" displayName=\"T\" "
                + "ref=\"A1:A2\" headerRowDxfId=\"0\"><tableColumns count=\"1\"><tableColumn id=\"1\" "
                + "name=\"H\"/></tableColumns></table>");
        zip.close();
        byte[] src = bytes.toByteArray();
        Workbook book = read(src);
        // a new rule of this writer's own on another sheet, so the table's sheet is unedited
        // and carried while the writer numbers the differential formats itself
        book.addSheet("New").addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 1, 0, 1, 0, 5, 0,
                CellStyle.DEFAULT.withStrikethrough(true)));
        java.util.Set<String> unedited = new java.util.HashSet<String>();
        unedited.add("S");
        // a carrying save, as the app makes one: the writer leaves the read tables to the source
        ByteArrayOutputStream carry = new ByteArrayOutputStream();
        book.writeForCarry(carry);
        byte[] out = com.codename1.impl.office.PackagePassthrough.carry(src, carry.toByteArray(), unedited);
        String table = part(out, "xl/tables/table1.xml");
        assertNotNull(table, part(out, "xl/worksheets/sheet1.xml") + part(out, "[Content_Types].xml"));
        int id = table.charAt(table.indexOf("headerRowDxfId=\"") + 16) - '0';
        String st = part(out, "xl/styles.xml");
        String dxfs = st.substring(st.indexOf("<dxfs"), st.indexOf("</dxfs>"));
        int at = -1;
        for (int i = 0; i <= id; i++) {
            at = dxfs.indexOf("<dxf>", at + 1);
        }
        // the header still names the italic record, not the bold or struck look
        assertTrue(dxfs.startsWith("<dxf><font><i/></font></dxf>", at), dxfs);
        assertTrue(dxfs.indexOf("<strike/>") > 0, dxfs);
    }
    @Test
    void blipEffectsKeepTheDrawingMlChildrenOnly() {
        assertNull(XlsxReader.blipEffects("<a:blip r:embed=\"rId1\"/>"));
        assertEquals("<a:alphaModFix amt=\"50000\"/><a:grayscl/>", XlsxReader.blipEffects(
                "<a:blip r:embed=\"rId1\"><a:alphaModFix amt=\"50000\"/><a:grayscl/><a:extLst><a:ext uri=\"u\">"
                + "<a14:useLocalDpi val=\"0\"/></a:ext></a:extLst></a:blip>"));
        assertNull(XlsxReader.blipEffects("<a:blip><a:extLst><a:ext uri=\"u\"/></a:extLst></a:blip>"));
        assertNull(XlsxReader.blipEffects("<a:blip><x:odd/></a:blip>"));
    }

    @Test
    void pictureKeepsItsImageEffectsUntilItsImageChanges() throws IOException {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("P");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        SheetPicture p = new SheetPicture(png, "image/png", 1, 1, 2, 2);
        p.xlsxBlipEffects = "<a:biLevel thresh=\"25000\"/>";
        sheet.addPicture(p);
        String d = drawing(write(book));
        assertNotNull(d);
        assertTrue(d.indexOf("\"><a:biLevel thresh=\"25000\"/></a:blip>") > 0, d);
        Workbook back = read(write(book));
        SheetPicture q = back.getSheet("P").getPictures().get(0);
        assertEquals("<a:biLevel thresh=\"25000\"/>", q.xlsxBlipEffects);
        assertNull(q.withImage(png, "image/png").xlsxBlipEffects);
    }
    @Test
    void indexedFillReadsAsTheLegacyPaletteColour() throws IOException {
        assertEquals(0x99CCFF, XlsxReader.indexedColor("44", false));
        assertEquals(0xFF0000, XlsxReader.indexedColor("2", false));
        assertEquals(CellStyle.NO_COLOR, XlsxReader.indexedColor("64", false));
        assertEquals(CellStyle.NO_COLOR, XlsxReader.indexedColor("44", true));
        String styles = "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/></font></fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill "
                + "patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor indexed=\"41\"/>"
                + "<bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<cellXfs count=\"2\"><xf fontId=\"0\" fillId=\"0\"/><xf fontId=\"0\" fillId=\"2\"/></cellXfs></styleSheet>";
        String sheet = "<worksheet " + NS + "><sheetData><row r=\"1\"><c r=\"A1\" s=\"1\"><v>1</v></c></row>"
                + "</sheetData></worksheet>";
        Workbook book = read(oneSheet(sheet, styles));
        assertEquals(0xCCFFFF, book.getSheet(0).getCellStyle(0, 0).getFillColor());
    }
}
