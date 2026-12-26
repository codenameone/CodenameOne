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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A sheet drawing the model does not hold (a shape with a hyperlink) is carried from the
/// source for an unedited sheet, in place of the writer's, whose part then leaves the package;
/// an edited sheet keeps the writer's drawing.
class XlsxSheetDrawingCarryTest {
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String SRC_DRAWING = "<xdr:wsDr xmlns:xdr=\"x\" xmlns:a=\"a\" xmlns:r=\"" + REL
            + "\"><xdr:twoCellAnchor><xdr:sp><xdr:nvSpPr><xdr:cNvPr id=\"2\" name=\"Box\">"
            + "<a:hlinkClick r:id=\"rId1\"/></xdr:cNvPr></xdr:nvSpPr></xdr:sp></xdr:twoCellAnchor></xdr:wsDr>";
    private static final String OUT_DRAWING = "<xdr:wsDr xmlns:xdr=\"x\"><xdr:twoCellAnchor><xdr:pic/>"
            + "</xdr:twoCellAnchor></xdr:wsDr>";
    private static final String OFFICE = "application/vnd.openxmlformats-officedocument.";

    private static byte[] pack(String drawing, String drawingRels) throws IOException {
        Map<String, String> p = new HashMap<String, String>();
        p.put("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + OFFICE + "spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + OFFICE
                + "spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"" + OFFICE + "drawing+xml\"/></Types>");
        p.put("_rels/.rels", "<Relationships xmlns=\"" + PKG + "\"><Relationship Id=\"rId1\" Type=\"" + REL
                + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
        p.put("xl/workbook.xml", "<workbook xmlns:r=\"" + REL + "\"><sheets><sheet name=\"S\" sheetId=\"1\" "
                + "r:id=\"rId1\"/></sheets></workbook>");
        p.put("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"" + PKG + "\"><Relationship Id=\"rId1\" Type=\""
                + REL + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
        p.put("xl/worksheets/sheet1.xml", "<worksheet xmlns:r=\"" + REL + "\"><sheetData/><drawing r:id=\"rId1\"/>"
                + "</worksheet>");
        p.put("xl/worksheets/_rels/sheet1.xml.rels", "<Relationships xmlns=\"" + PKG + "\"><Relationship Id=\"rId1\" "
                + "Type=\"" + REL + "/drawing\" Target=\"../drawings/drawing1.xml\"/></Relationships>");
        p.put("xl/drawings/drawing1.xml", drawing);
        if (drawingRels != null) {
            p.put("xl/drawings/_rels/drawing1.xml.rels", drawingRels);
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(b);
        for (Map.Entry<String, String> e : p.entrySet()) {
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(e.getValue().getBytes("UTF-8"));
            zip.closeEntry();
        }
        zip.close();
        return b.toByteArray();
    }

    private static Map<String, String> parts(byte[] file) throws IOException {
        Map<String, String> m = new HashMap<String, String>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file));
        ZipEntry e = in.getNextEntry();
        while (e != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            while (n > 0) {
                b.write(buf, 0, n);
                n = in.read(buf);
            }
            m.put(e.getName(), new String(b.toByteArray(), "UTF-8"));
            e = in.getNextEntry();
        }
        return m;
    }

    private static byte[] source() throws IOException {
        return pack(SRC_DRAWING, "<Relationships xmlns=\"" + PKG + "\"><Relationship Id=\"rId1\" Type=\"" + REL
                + "/hyperlink\" Target=\"https://example.com/\" TargetMode=\"External\"/></Relationships>");
    }

    @Test
    void uneditedSheetTakesTheSourceDrawingAndDropsTheWriters() throws IOException {
        Set<String> unedited = new HashSet<String>();
        unedited.add("S");
        Map<String, String> m = parts(PackagePassthrough.carry(source(), pack(OUT_DRAWING, null), unedited));
        String sheet = m.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.indexOf("<drawing ") >= 0);
        assertEquals(sheet.indexOf("<drawing "), sheet.lastIndexOf("<drawing "));
        String rels = m.get("xl/worksheets/_rels/sheet1.xml.rels");
        int t = rels.indexOf("Target=\"/") + 9;
        String carried = rels.substring(t, rels.indexOf('"', t));
        assertTrue(m.get(carried).indexOf("hlinkClick") >= 0, carried);
        int slash = carried.lastIndexOf('/') + 1;
        assertNotNull(m.get(carried.substring(0, slash) + "_rels/" + carried.substring(slash) + ".rels"));
        for (Map.Entry<String, String> e : m.entrySet()) {
            assertFalse(e.getValue().indexOf("<xdr:pic/>") >= 0, e.getKey());
        }
        String types = m.get("[Content_Types].xml");
        assertFalse("xl/drawings/drawing1.xml".equals(carried));
        assertNull(m.get("xl/drawings/drawing1.xml"));
        assertFalse(types.indexOf("/xl/drawings/drawing1.xml\"") >= 0, types);
        assertTrue(types.indexOf("/" + carried + "\"") >= 0, types);
    }

    @Test
    void editedSheetKeepsTheWritersDrawingAndAddsTheSourceShapes() throws IOException {
        Map<String, String> m = parts(PackagePassthrough.carry(source(), pack(OUT_DRAWING, null),
                new HashSet<String>()));
        String d = m.get("xl/drawings/drawing1.xml");
        assertTrue(d.indexOf("<xdr:pic/>") >= 0, d);
        assertTrue(d.indexOf("name=\"Box\"") > d.indexOf("<xdr:pic/>"), d);
        // the prefixes the shape uses are declared on the written root
        assertTrue(d.indexOf("xmlns:a=\"a\"") > 0 && d.indexOf("xmlns:r=\"" + REL + "\"") > 0, d);
        int id = d.indexOf("r:id=\"") + 6;
        String rid = d.substring(id, d.indexOf('"', id));
        String rels = m.get("xl/drawings/_rels/drawing1.xml.rels");
        assertNotNull(rels);
        int at = rels.indexOf("Id=\"" + rid + "\"");
        assertTrue(at >= 0, rels);
        assertTrue(rels.indexOf("https://example.com/", at) > at, rels);
    }

    @Test
    void sheetWhoseRowsMovedDropsTheSourceShapes() throws IOException {
        byte[] out = pack(OUT_DRAWING, null);
        Map<String, String> w = parts(out);
        w.put("xl/worksheets/sheet1.xml", w.get("xl/worksheets/sheet1.xml").replace("</worksheet>",
                "<!--cn1-ext moved--></worksheet>"));
        Map<String, String> m = parts(PackagePassthrough.carry(source(), repack(w), new HashSet<String>()));
        assertEquals(OUT_DRAWING, m.get("xl/drawings/drawing1.xml"));
        assertFalse(m.get("xl/worksheets/sheet1.xml").indexOf("cn1-ext") >= 0);
    }

    @Test
    void carriedShapesTakeIdsNoWrittenPictureHas() throws IOException {
        String out = "<xdr:wsDr xmlns:xdr=\"x\"><xdr:twoCellAnchor><xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"2\" "
                + "name=\"Picture 1\"/></xdr:nvPicPr></xdr:pic></xdr:twoCellAnchor></xdr:wsDr>";
        String src = "<xdr:wsDr xmlns:xdr=\"x\" xmlns:a=\"a\"><xdr:twoCellAnchor><xdr:sp><xdr:nvSpPr>"
                + "<xdr:cNvPr id=\"2\" name=\"Box\"/></xdr:nvSpPr></xdr:sp></xdr:twoCellAnchor>"
                + "<xdr:twoCellAnchor><xdr:cxnSp><xdr:nvCxnSpPr><xdr:cNvPr id=\"3\" name=\"Line\"/><xdr:cNvCxnSpPr>"
                + "<a:stCxn id=\"2\" idx=\"1\"/><a:endCxn id=\"9\" idx=\"0\"/></xdr:cNvCxnSpPr></xdr:nvCxnSpPr>"
                + "</xdr:cxnSp></xdr:twoCellAnchor></xdr:wsDr>";
        Map<String, String> m = parts(PackagePassthrough.carry(pack(src, null), pack(out, null),
                new HashSet<String>()));
        String d = m.get("xl/drawings/drawing1.xml");
        assertTrue(d.indexOf("<xdr:cNvPr id=\"3\" name=\"Box\"/>") > 0, d);
        assertTrue(d.indexOf("<xdr:cNvPr id=\"4\" name=\"Line\"/>") > 0, d);
        // the connector follows the box it joined, and the link to a shape not carried goes
        assertTrue(d.indexOf("<a:stCxn id=\"3\" idx=\"1\"/>") > 0, d);
        assertFalse(d.indexOf("endCxn") >= 0, d);
    }

    @Test
    void shapeInAlternateContentIsCarriedWithItsWrapper() throws IOException {
        String src = "<xdr:wsDr xmlns:xdr=\"x\" xmlns:a=\"a\" xmlns:mc=\"m\"><mc:AlternateContent>"
                + "<mc:Choice xmlns:a14=\"q\" Requires=\"a14\"><xdr:twoCellAnchor><xdr:sp><xdr:nvSpPr>"
                + "<xdr:cNvPr id=\"5\" name=\"Note\"><a14:x/></xdr:cNvPr></xdr:nvSpPr></xdr:sp></xdr:twoCellAnchor>"
                + "</mc:Choice><mc:Fallback/></mc:AlternateContent></xdr:wsDr>";
        Map<String, String> m = parts(PackagePassthrough.carry(pack(src, null), pack(OUT_DRAWING, null),
                new HashSet<String>()));
        String d = m.get("xl/drawings/drawing1.xml");
        assertTrue(d.indexOf("<mc:AlternateContent><mc:Choice xmlns:a14=\"q\"") > 0, d);
        assertTrue(d.indexOf("name=\"Note\"") > 0 && d.indexOf("xmlns:mc=\"m\"") > 0, d);
        assertEquals(d.indexOf("<mc:AlternateContent>"), d.lastIndexOf("<mc:AlternateContent>"), d);
    }

    @Test
    void sheetWhoseRowsMovedMovesTheSourceShapes() throws IOException {
        String src = "<xdr:wsDr xmlns:xdr=\"x\"><xdr:twoCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:row>4"
                + "</xdr:row></xdr:from><xdr:to><xdr:col>1</xdr:col><xdr:row>6</xdr:row></xdr:to><xdr:sp>"
                + "<xdr:nvSpPr><xdr:cNvPr id=\"2\" name=\"Box\"/></xdr:nvSpPr></xdr:sp></xdr:twoCellAnchor></xdr:wsDr>";
        Map<String, String> w = parts(pack(OUT_DRAWING, null));
        w.put("xl/worksheets/sheet1.xml", w.get("xl/worksheets/sheet1.xml").replace("</worksheet>",
                "<!--cn1-ext moved r2:3 n53--></worksheet>"));
        Map<String, String> m = parts(PackagePassthrough.carry(pack(src, null), repack(w), new HashSet<String>()));
        String d = m.get("xl/drawings/drawing1.xml");
        assertTrue(d.indexOf("<xdr:row>7</xdr:row>") > 0 && d.indexOf("<xdr:row>9</xdr:row>") > 0, d);
        assertFalse(m.get("xl/worksheets/sheet1.xml").indexOf("cn1-ext") >= 0);
    }

    private static byte[] repack(Map<String, String> p) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(b);
        for (Map.Entry<String, String> e : p.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue().getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return b.toByteArray();
    }
}
