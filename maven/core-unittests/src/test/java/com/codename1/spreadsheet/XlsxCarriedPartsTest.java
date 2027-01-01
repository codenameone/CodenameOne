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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What an XLSX save keeps that the model holds only as the source had it: cell protection,
/// theme tab colours, built-in names, data connections and picture outlines.
class XlsxCarriedPartsTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private static byte[] file() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets>"
                + "<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"T\" sheetId=\"2\" r:id=\"rId2\"/></sheets>"
                + "<definedNames><definedName name=\"_xlnm.Print_Area\" localSheetId=\"1\">T!$A$1:$B$2</definedName>"
                + "<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"0\" hidden=\"1\">S!$A$1:$C$1"
                + "</definedName></definedNames></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/"
                + "sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/"
                + "sheet2.xml\"/><Relationship Id=\"rId3\" Type=\"" + REL + "/connections\" Target=\"connections.xml\"/>"
                + "</Relationships>");
        put(zip, "xl/styles.xml", "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/>"
                + "<name val=\"Calibri\"/></font></fonts><cellXfs count=\"3\"><xf fontId=\"0\"/>"
                + "<xf fontId=\"0\" applyProtection=\"1\"><protection locked=\"0\"/></xf>"
                + "<xf fontId=\"0\" applyProtection=\"1\"><protection hidden=\"1\"/></xf></cellXfs></styleSheet>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetPr><tabColor theme=\"5\" tint=\"0.5\"/>"
                + "</sheetPr><sheetData><row r=\"1\"><c r=\"A1\" s=\"1\"><v>1</v></c><c r=\"B1\" s=\"2\"><f>A1*2</f>"
                + "<v>2</v></c></row></sheetData><sheetProtection sheet=\"1\"/></worksheet>");
        put(zip, "xl/worksheets/sheet2.xml", "<worksheet " + NS + "><sheetData/></worksheet>");
        put(zip, "xl/connections.xml", "<connections " + NS + "><connection id=\"1\" name=\"Query\" type=\"5\" "
                + "refreshedVersion=\"6\"><dbPr connection=\"Provider=X\" command=\"SELECT 1\"/></connection>"
                + "</connections>");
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
    void cellProtectionIsReadAndSurvivesAnEditedLook() throws IOException {
        Workbook book = read(file());
        Sheet s = book.getSheet(0);
        assertFalse(s.getCellStyle(0, 0).isLocked());
        assertTrue(s.getCellStyle(0, 1).isFormulaHidden());
        assertTrue(s.getCellStyle(0, 1).isLocked());
        // an edit of the look must not unlock or reveal anything
        s.setCellStyle(0, 0, s.getCellStyle(0, 0).withBold(true));
        s.setCellStyle(0, 1, s.getCellStyle(0, 1).withItalic(true));
        Sheet again = read(write(book)).getSheet(0);
        assertFalse(again.getCellStyle(0, 0).isLocked());
        assertTrue(again.getCellStyle(0, 0).isBold());
        assertTrue(again.getCellStyle(0, 1).isFormulaHidden());
        String styles = part(write(book), "xl/styles.xml");
        assertTrue(styles.indexOf("<protection locked=\"0\"/>") >= 0, styles);
        assertTrue(styles.indexOf("<protection hidden=\"1\"/>") >= 0, styles);
    }

    @Test
    void protectionKeepsLooksApart() {
        assertFalse(CellStyle.DEFAULT.withLocked(false).equals(CellStyle.DEFAULT));
        assertEquals(CellStyle.DEFAULT, CellStyle.DEFAULT.withLocked(false).withLocked(true));
        assertFalse(CellStyle.DEFAULT.withFormulaHidden(true).equals(CellStyle.DEFAULT));
    }

    @Test
    void themeTabColorIsKeptUntilChanged() throws IOException {
        Workbook book = read(file());
        String sheet = part(write(book), "xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("<tabColor theme=\"5\" tint=\"0.5\"/>") >= 0, sheet);
        book.getSheet(0).setTabColor(0x112233);
        sheet = part(write(book), "xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("theme=\"5\"") < 0, sheet);
        assertTrue(sheet.indexOf("rgb=\"FF112233\"") >= 0, sheet);
    }

    @Test
    void builtinNamesAreKeptWhileTheSheetsAreUnchanged() throws IOException {
        Workbook book = read(file());
        String wb = part(write(book), "xl/workbook.xml");
        assertTrue(wb.indexOf("name=\"_xlnm.Print_Area\" localSheetId=\"1\">T!$A$1:$B$2<") >= 0, wb);
        assertTrue(wb.indexOf("name=\"_xlnm._FilterDatabase\" localSheetId=\"0\" hidden=\"1\"") >= 0, wb);
        book.renameSheet(1, "U");
        wb = part(write(book), "xl/workbook.xml");
        // T's print area goes with its name; nothing of S changed
        assertTrue(wb.indexOf("_xlnm.Print_Area") < 0, wb);
        assertTrue(wb.indexOf("name=\"_xlnm._FilterDatabase\" localSheetId=\"0\" hidden=\"1\">S!$A$1:$C$1<") >= 0, wb);
    }

    @Test
    void connectionsPartIsWrittenBack() throws IOException {
        byte[] out = write(read(file()));
        String c = part(out, "xl/connections.xml");
        assertNotNull(c);
        assertTrue(c.indexOf("command=\"SELECT 1\"") >= 0, c);
        assertTrue(part(out, "xl/_rels/workbook.xml.rels").indexOf("/connections\"") >= 0);
        assertTrue(part(out, "[Content_Types].xml").indexOf("connections+xml") >= 0);
        assertNull(part(write(new Workbook()), "xl/connections.xml"));
    }

    @Test
    void pictureOutlineIsTakenOnlyInTheDrawingNamespace() {
        assertEquals("<a:noFill/><a:ln w=\"9525\"><a:noFill/></a:ln>", XlsxReader.shapeStyle("<xdr:spPr><a:xfrm/>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/><a:ln w=\"9525\"><a:noFill/></a:ln>"
                + "</xdr:spPr>"));
        assertNull(XlsxReader.shapeStyle("<xdr:spPr><a:prstGeom prst=\"rect\"/></xdr:spPr>"));
        assertNull(XlsxReader.shapeStyle("<xdr:spPr><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
                + "<x:ext/></xdr:spPr>"));
        // a repeated declaration of the drawing namespace is dropped; an extension that
        // declares its own prefix is kept as it is
        String a = " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"";
        String hidden = "<a:extLst><a:ext uri=\"{909E8E84-426E-40DD-AFC4-6F175D3DCCD1}\"><a14:hiddenFill"
                + " xmlns:a14=\"http://schemas.microsoft.com/office/drawing/2010/main\"><a:solidFill>"
                + "<a:srgbClr val=\"FFFFFF\"/></a:solidFill></a14:hiddenFill></a:ext></a:extLst>";
        assertEquals("<a:noFill /><a:ln><a:noFill /></a:ln>" + hidden, XlsxReader.shapeStyle("<xdr:spPr>"
                + "<a:prstGeom prst=\"rect\"" + a + "><a:avLst /></a:prstGeom><a:noFill" + a + " /><a:ln" + a
                + "><a:noFill /></a:ln>" + hidden + "</xdr:spPr>"));
        assertNull(XlsxReader.shapeStyle("<xdr:spPr><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
                + "<a14:hiddenFill/></xdr:spPr>"));
    }

    @Test
    void aCommentUnderTheXPrefixKeepsItsRunsUnprefixed() {
        assertEquals("<text><r><rPr><b /><sz val=\"9\" /></rPr><t>Code10</t></r></text>",
                XlsxReader.withoutXPrefix("<x:text><x:r><x:rPr><x:b /><x:sz val=\"9\" /></x:rPr>"
                        + "<x:t>Code10</x:t></x:r></x:text>", 0));
    }

    @Test
    void aStyleSheetUnderTheXPrefixIsReadAsTheWriterWritesIt() {
        String main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
        assertEquals("<styleSheet xmlns:x=\"" + main + "\"><fonts><font><scheme val=\"minor\" /></font></fonts>"
                + "</styleSheet>", XlsxReader.withoutMainPrefix("<x:styleSheet xmlns:x=\"" + main + "\"><x:fonts>"
                + "<x:font><x:scheme val=\"minor\" /></x:font></x:fonts></x:styleSheet>", "styleSheet"));
        // x bound to something else, or a default namespace beside it, is left alone
        String other = "<x:styleSheet xmlns:x=\"urn:other\"><x:fonts/></x:styleSheet>";
        assertEquals(other, XlsxReader.withoutMainPrefix(other, "styleSheet"));
        String both = "<x:styleSheet xmlns=\"urn:d\" xmlns:x=\"" + main + "\"><x:fonts/></x:styleSheet>";
        assertEquals(both, XlsxReader.withoutMainPrefix(both, "styleSheet"));
    }

    private static byte[] oneSheet(String sheetName, String styles) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets><sheet name=\""
                + sheetName + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/"
                + "sheet1.xml\"/></Relationships>");
        put(zip, "xl/styles.xml", styles);
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\"><c r=\"A1\" s=\"1\">"
                + "<v>1</v></c><c r=\"B1\"><v>2</v></c></row></sheetData></worksheet>");
        zip.close();
        return bytes.toByteArray();
    }

    @Test
    void strictFirstBorderKeepsItsSideNames() throws IOException {
        byte[] src = oneSheet("S", "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/></font></fonts>"
                + "<borders count=\"2\"><border><start/><end/><top/><bottom/><diagonal/></border>"
                + "<border><left style=\"thin\"/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellXfs count=\"2\"><xf fontId=\"0\" borderId=\"0\"/><xf fontId=\"0\" borderId=\"1\"/></cellXfs>"
                + "</styleSheet>");
        Workbook book = read(src);
        assertEquals(CellStyle.BORDER_LEFT, book.getSheet(0).getCellStyle(0, 0).getBorders());
        String styles = part(write(book), "xl/styles.xml");
        assertTrue(styles.indexOf("<border><start/><end/>") >= 0, styles);
        assertTrue(styles.indexOf("<left style=\"thin\"") >= 0, styles);
        assertEquals(CellStyle.BORDER_LEFT, read(write(book)).getSheet(0).getCellStyle(0, 0).getBorders());
        assertEquals(0, read(write(book)).getSheet(0).getCellStyle(0, 1).getBorders());
    }

    @Test
    void frozenPaneThatFreezesNothingIsKept() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets><sheet name=\"S\" "
                + "sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/"
                + "sheet1.xml\"/></Relationships>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetViews><sheetView workbookViewId=\"0\">"
                + "<pane topLeftCell=\"A1\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>"
                + "<sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row></sheetData></worksheet>");
        zip.close();
        Workbook book = read(bytes.toByteArray());
        assertEquals(0, book.getSheet(0).getFrozenRows());
        String sheet = part(write(book), "xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("<pane topLeftCell=\"A1\" activePane=\"bottomLeft\" state=\"frozen\"/>") >= 0, sheet);
        // a real freeze is the model's
        book.getSheet(0).setFrozenPanes(2, 0);
        sheet = part(write(book), "xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("ySplit=\"2\"") >= 0, sheet);
    }

    @Test
    void codeNameSplitPaneAndCommentBoxAreKept() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        put(zip, "xl/workbook.xml", "<workbook " + NS + " xmlns:r=\"" + REL + "\"><sheets><sheet name=\"S\" "
                + "sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(zip, "xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                + "2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL + "/worksheet\" Target=\"worksheets/"
                + "sheet1.xml\"/></Relationships>");
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetPr codeName=\"Sheet9\" filterMode=\"1\"/>"
                + "<sheetViews><sheetView workbookViewId=\"0\"><pane xSplit=\"12540\" topLeftCell=\"K1\"/>"
                + "</sheetView></sheetViews><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row></sheetData>"
                + "</worksheet>");
        put(zip, "xl/worksheets/_rels/sheet1.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL + "/comments\" "
                + "Target=\"../comments1.xml\"/></Relationships>");
        put(zip, "xl/comments1.xml", "<comments " + NS + " xmlns:mc=\"http://schemas.openxmlformats.org/"
                + "markup-compatibility/2006\" xmlns:v2=\"urn:v2\"><authors><author>a</author></authors>"
                + "<commentList><comment ref=\"A1\" authorId=\"0\"><text><t>Hi</t></text><mc:AlternateContent>"
                + "<mc:Choice Requires=\"v2\"><commentPr locked=\"0\"/></mc:Choice><mc:Fallback/>"
                + "</mc:AlternateContent></comment></commentList></comments>");
        zip.close();
        Workbook book = read(bytes.toByteArray());
        byte[] out = write(book);
        String sheet = part(out, "xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("<sheetPr codeName=\"Sheet9\">") >= 0, sheet);
        assertFalse(sheet.indexOf("filterMode") >= 0, sheet);
        assertTrue(sheet.indexOf("<pane xSplit=\"12540\" topLeftCell=\"K1\"/>") >= 0, sheet);
        String comments = null;
        for (int i = 1; i < 4 && comments == null; i++) {
            comments = part(out, "xl/comments" + i + ".xml");
        }
        assertNotNull(comments);
        assertTrue(comments.indexOf("<mc:AlternateContent xmlns:mc=") >= 0, comments);
        assertTrue(comments.indexOf("xmlns:v2=\"urn:v2\"") >= 0, comments);
        // an edited comment is the model's: no box from the source
        book.getSheet(0).setCellComment(0, 0, "Changed");
        out = write(book);
        comments = null;
        for (int i = 1; i < 4 && comments == null; i++) {
            comments = part(out, "xl/comments" + i + ".xml");
        }
        assertFalse(comments.indexOf("commentPr") >= 0, comments);
        // a frozen pane replaces the split one
        book.getSheet(0).setFrozenPanes(1, 0);
        sheet = part(write(book), "xl/worksheets/sheet1.xml");
        assertFalse(sheet.indexOf("12540") >= 0, sheet);
    }

    @Test
    void escapedSheetNameCountsEachEscapeAsOneCharacter() throws IOException {
        // 27 characters and one escaped line break: within Excel's 31, though 34 as written
        String name = "abcdefghijklmnopqrstuvwxyz0_x000a_";
        byte[] src = oneSheet(name, "<styleSheet " + NS + "><fonts count=\"1\"><font><sz val=\"11\"/></font>"
                + "</fonts><cellXfs count=\"2\"><xf fontId=\"0\"/><xf fontId=\"0\"/></cellXfs></styleSheet>");
        Workbook book = read(src);
        assertEquals(name, read(write(book)).getSheet(0).getName());
    }
}
