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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What an Excel file's drawing, charts and theme parts give the model when read.
class XlsxDrawingReadTest {
    private static Workbook sample() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Data");
        for (int r = 0; r < 6; r++) {
            s.setCellValue(r, 0, "M" + r);
            s.setCellValue(r, 1, Double.valueOf(r * 3));
            s.setCellValue(r, 2, Double.valueOf(r * 2));
        }
        return book;
    }

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static Workbook read(Map<String, String> parts) throws IOException {
        return Workbook.read(new ByteArrayInputStream(zip(parts)), Workbook.Format.XLSX);
    }

    private static Map<String, String> parts(byte[] zip) throws IOException {
        Map<String, String> map = new LinkedHashMap<String, String>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            byte[] buf = new byte[8192];
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                    b.write(buf, 0, n);
                }
                map.put(e.getName(), new String(b.toByteArray(), "ISO-8859-1"));
            }
        }
        return map;
    }

    private static byte[] zip(Map<String, String> parts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        for (Map.Entry<String, String> e : parts.entrySet()) {
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(e.getValue().getBytes("ISO-8859-1"));
            zip.closeEntry();
        }
        zip.close();
        return bytes.toByteArray();
    }

    @Test
    void aSeriesNamedByTextKeepsTheChart() throws IOException {
        Workbook book = sample();
        book.getSheet(0).setCharts(Arrays.asList(new SheetChart(SheetChart.LINE, 0, 0, 5, 1),
                new SheetChart(SheetChart.LINE, 0, 0, 5, 2)));
        Map<String, String> p = parts(write(book));
        String c = p.get("xl/charts/chart2.xml");
        int at = c.indexOf("<c:ser>");
        assertTrue(at > 0, c);
        // a series whose name is a literal, as LibreOffice writes one, not a cell
        p.put("xl/charts/chart2.xml", c.substring(0, at + 7)
                + "<c:tx><c:strRef><c:f>standard</c:f></c:strRef></c:tx>" + c.substring(at + 7));
        List<SheetChart> back = read(p).getSheet(0).getCharts();
        assertEquals(2, back.size());
    }

    @Test
    void oneCellAndAbsoluteAnchoredPicturesAreReadAndKept() throws IOException {
        Workbook book = sample();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        book.getSheet(0).setPictures(Arrays.asList(new SheetPicture(png, "image/png", 2, 3, 4, 2),
                new SheetPicture(png, "image/png", 8, 1, 1, 1)));
        Map<String, String> p = parts(write(book));
        String d = p.get("xl/drawings/drawing1.xml");
        int first = d.indexOf("<xdr:twoCellAnchor");
        int second = d.indexOf("<xdr:twoCellAnchor", first + 1);
        String one = d.substring(first, second);
        String two = d.substring(second, d.indexOf("</xdr:wsDr>"));
        one = "<xdr:oneCellAnchor>" + one.substring(one.indexOf("<xdr:from>"), one.indexOf("<xdr:to>"))
                + "<xdr:ext cx=\"1219200\" cy=\"571500\"/>"
                + one.substring(one.indexOf("<xdr:pic>")).replace("</xdr:twoCellAnchor>", "</xdr:oneCellAnchor>");
        two = "<xdr:absoluteAnchor><xdr:pos x=\"609600\" y=\"1905000\"/><xdr:ext cx=\"609600\" cy=\"190500\"/>"
                + two.substring(two.indexOf("<xdr:pic>")).replace("</xdr:twoCellAnchor>", "</xdr:absoluteAnchor>");
        p.put("xl/drawings/drawing1.xml", d.substring(0, first) + one + two + "</xdr:wsDr>");
        Workbook back = read(p);
        List<SheetPicture> pics = back.getSheet(0).getPictures();
        assertEquals(2, pics.size());
        SheetPicture a = pics.get(0);
        assertEquals(2, a.getRow());
        assertEquals(3, a.getColumn());
        assertEquals(3, a.getRows());
        assertEquals(2, a.getColumns());
        assertEquals(10, pics.get(1).getRow());
        assertEquals(1, pics.get(1).getColumn());
        // written back as the anchors they were
        String again = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(again.indexOf("<xdr:oneCellAnchor><xdr:from><xdr:col>3</xdr:col>") >= 0, again);
        assertTrue(again.indexOf("<xdr:ext cx=\"1219200\" cy=\"571500\"/>") >= 0, again);
        assertTrue(again.indexOf("<xdr:absoluteAnchor><xdr:pos x=\"609600\" y=\"1905000\"/>") >= 0, again);
        // a moved picture is written from the model, never with its stale anchor
        back.getSheet(0).setPictures(Arrays.asList(pics.get(0).withPlace(0, 0, 1, 1)));
        String moved = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(moved.indexOf("oneCellAnchor") < 0 && moved.indexOf("<xdr:twoCellAnchor") >= 0, moved);
    }

    @Test
    void aPicturesMacroBindingIsKept() throws IOException {
        Workbook book = sample();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        book.getSheet(0).setPictures(Arrays.asList(new SheetPicture(png, "image/png", 2, 3, 4, 2)));
        Map<String, String> p = parts(write(book));
        String d = p.get("xl/drawings/drawing1.xml");
        assertTrue(d.indexOf("<xdr:pic>") >= 0, d);
        p.put("xl/drawings/drawing1.xml", d.replace("<xdr:pic>", "<xdr:pic macro=\"Report.Run\">"));
        Workbook back = read(p);
        // the binding is written back as text; nothing runs it
        String again = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(again.indexOf("<xdr:pic macro=\"Report.Run\">") >= 0, again);
        // and follows the picture when it moves
        back.getSheet(0).setPictures(Arrays.asList(back.getSheet(0).getPictures().get(0).withPlace(0, 0, 1, 1)));
        String moved = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(moved.indexOf("macro=\"Report.Run\"") >= 0, moved);
    }

    @Test
    void oneCellAndAbsoluteAnchoredChartsAreReadAndKept() throws IOException {
        Workbook book = sample();
        book.getSheet(0).setCharts(Arrays.asList(new SheetChart(SheetChart.LINE, 0, 0, 5, 1).withPlace(2, 3, 4, 2),
                new SheetChart(SheetChart.COLUMN, 0, 0, 5, 2).withPlace(8, 1, 1, 1)));
        Map<String, String> p = parts(write(book));
        String d = p.get("xl/drawings/drawing1.xml");
        int first = d.indexOf("<xdr:twoCellAnchor");
        int second = d.indexOf("<xdr:twoCellAnchor", first + 1);
        String one = d.substring(first, second);
        String two = d.substring(second, d.indexOf("</xdr:wsDr>"));
        one = "<xdr:oneCellAnchor>" + one.substring(one.indexOf("<xdr:from>"), one.indexOf("<xdr:to>"))
                + "<xdr:ext cx=\"1219200\" cy=\"571500\"/>" + one.substring(one.indexOf("<xdr:graphicFrame"))
                .replace("</xdr:twoCellAnchor>", "</xdr:oneCellAnchor>");
        two = "<xdr:absoluteAnchor><xdr:pos x=\"609600\" y=\"1905000\"/><xdr:ext cx=\"609600\" cy=\"190500\"/>"
                + two.substring(two.indexOf("<xdr:graphicFrame")).replace("</xdr:twoCellAnchor>", "</xdr:absoluteAnchor>");
        p.put("xl/drawings/drawing1.xml", d.substring(0, first) + one + two + "</xdr:wsDr>");
        Workbook back = read(p);
        List<SheetChart> charts = back.getSheet(0).getCharts();
        assertEquals(2, charts.size());
        assertEquals(2, charts.get(0).getRow());
        assertEquals(3, charts.get(0).getColumn());
        assertEquals(3, charts.get(0).getRows());
        assertEquals(2, charts.get(0).getColumns());
        assertEquals(10, charts.get(1).getRow());
        assertEquals(1, charts.get(1).getColumn());
        String again = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(again.indexOf("<xdr:oneCellAnchor><xdr:from><xdr:col>3</xdr:col>") >= 0, again);
        assertTrue(again.indexOf("<xdr:ext cx=\"1219200\" cy=\"571500\"/>") >= 0, again);
        assertTrue(again.indexOf("<xdr:absoluteAnchor><xdr:pos x=\"609600\" y=\"1905000\"/>") >= 0, again);
        assertTrue(again.indexOf("</xdr:absoluteAnchor>") >= 0, again);
        back.getSheet(0).setCharts(Arrays.asList(charts.get(0).withPlace(0, 0, 1, 1)));
        String moved = parts(write(back)).get("xl/drawings/drawing1.xml");
        assertTrue(moved.indexOf("oneCellAnchor") < 0 && moved.indexOf("<xdr:twoCellAnchor") >= 0, moved);
    }

    @Test
    void theThemeTheWorkbookNamesWins() throws IOException {
        Map<String, String> src = parts(write(sample()));
        Map<String, String> p = new LinkedHashMap<String, String>();
        String ns = "http://schemas.openxmlformats.org/drawingml/2006/main";
        // a stray theme read first, then the one the workbook's relations name
        p.put("xl/theme/stray.xml", "<a:theme xmlns:a=\"" + ns + "\" name=\"Stray\"/>");
        p.put("xl/theme/theme1.xml", "<a:theme xmlns:a=\"" + ns + "\" name=\"Real\"/>");
        for (Map.Entry<String, String> e : src.entrySet()) {
            if (!e.getKey().startsWith("xl/theme/")) {
                p.put(e.getKey(), e.getValue());
            }
        }
        String rels = p.get("xl/_rels/workbook.xml.rels");
        assertNotNull(rels);
        if (rels.indexOf("theme/theme1.xml") < 0) {
            p.put("xl/_rels/workbook.xml.rels", rels.replace("</Relationships>",
                    "<Relationship Id=\"rIdT\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                    + "relationships/theme\" Target=\"theme/theme1.xml\"/></Relationships>"));
        }
        Workbook back = read(p);
        assertTrue(back.xlsxTheme != null && back.xlsxTheme.indexOf("Real") > 0, back.xlsxTheme);
    }
}
