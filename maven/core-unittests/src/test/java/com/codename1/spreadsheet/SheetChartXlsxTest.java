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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Charts written to an Excel file as DrawingML and read back.
class SheetChartXlsxTest {
    private static Workbook sample(List<SheetChart> charts) {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Sales 'Q1' NY");
        s.setCellValue(0, 0, "Month");
        s.setCellValue(0, 1, "North");
        s.setCellValue(0, 2, "South");
        for (int r = 1; r < 5; r++) {
            s.setCellValue(r, 0, "M" + r);
            s.setCellValue(r, 1, Double.valueOf(r * 3));
            s.setCellValue(r, 2, Double.valueOf(r * 2));
        }
        for (int r = 6; r < 10; r++) {
            s.setCellValue(r, 0, Double.valueOf(r));
            s.setCellValue(r, 1, Double.valueOf(r * r));
        }
        s.setCharts(charts);
        return book;
    }

    private static List<SheetChart> allKinds() {
        List<SheetChart> list = new ArrayList<SheetChart>();
        list.add(new SheetChart(SheetChart.COLUMN, 0, 0, 4, 2).withTitle("Sales & more <q>"));
        list.add(new SheetChart(SheetChart.BAR, 0, 0, 4, 2).withPlace(20, 1, 10, 4));
        list.add(new SheetChart(SheetChart.LINE, 6, 0, 9, 1).withTitle("Squares"));
        list.add(new SheetChart(SheetChart.PIE, 0, 0, 4, 1).withPlace(2, 8, 12, 7));
        list.add(new SheetChart(SheetChart.SCATTER, 6, 0, 9, 1));
        list.add(new SheetChart(SheetChart.LINE, 6, 1, 9, 1).withTitle("One column"));
        return list;
    }

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static Map<String, String> parts(byte[] zip) throws IOException {
        Map<String, String> map = new LinkedHashMap<String, String>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
        byte[] buf = new byte[8192];
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            map.put(e.getName(), new String(b.toByteArray(), "UTF-8"));
        }
        return map;
    }

    private static byte[] zip(Map<String, String> parts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        for (Map.Entry<String, String> e : parts.entrySet()) {
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(e.getValue().getBytes("UTF-8"));
            zip.closeEntry();
        }
        zip.close();
        return bytes.toByteArray();
    }

    @Test
    void everyKindRoundTrips() throws IOException {
        List<SheetChart> charts = allKinds();
        byte[] file = write(sample(charts));
        Workbook back = Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX);
        assertEquals(charts, back.getSheet(0).getCharts());
        assertEquals("Sales 'Q1' NY", back.getSheet(0).getName());
        // and once more, through what was read
        byte[] again = write(back);
        assertEquals(charts, Workbook.read(new ByteArrayInputStream(again), Workbook.Format.XLSX)
                .getSheet(0).getCharts());
    }

    @Test
    void writesThePartsExcelNeeds() throws IOException {
        Map<String, String> p = parts(write(sample(allKinds())));
        assertTrue(p.get("xl/worksheets/sheet1.xml").contains("<drawing r:id=\"rId1\"/></worksheet>"));
        assertTrue(p.containsKey("xl/worksheets/_rels/sheet1.xml.rels"));
        assertTrue(p.containsKey("xl/drawings/drawing1.xml"));
        assertTrue(p.containsKey("xl/drawings/_rels/drawing1.xml.rels"));
        for (int i = 1; i <= 6; i++) {
            assertTrue(p.containsKey("xl/charts/chart" + i + ".xml"), "chart " + i);
            assertTrue(p.get("[Content_Types].xml").contains("/xl/charts/chart" + i + ".xml"));
        }
        assertTrue(p.get("[Content_Types].xml").contains("/xl/drawings/drawing1.xml"));
        String column = p.get("xl/charts/chart1.xml");
        assertTrue(column.contains("<c:barDir val=\"col\"/>"));
        assertTrue(column.contains("<c:f>'Sales ''Q1'' NY'!$B$1</c:f>"), "series named by its header");
        assertTrue(column.contains("<c:f>'Sales ''Q1'' NY'!$A$2:$A$5</c:f>"));
        assertTrue(column.contains("Sales &amp; more &lt;q&gt;"));
        assertTrue(p.get("xl/charts/chart2.xml").contains("<c:barDir val=\"bar\"/>"));
        assertTrue(p.get("xl/charts/chart4.xml").contains("<c:pieChart>"));
        assertTrue(p.get("xl/charts/chart5.xml").contains("<c:xVal>"));
        assertTrue(!p.get("xl/charts/chart3.xml").contains("<c:tx><c:strRef>"), "numbers on top name nothing");
    }

    @Test
    void aSheetWithoutChartsHasNoDrawing() throws IOException {
        Map<String, String> p = parts(write(sample(new ArrayList<SheetChart>())));
        assertTrue(!p.get("xl/worksheets/sheet1.xml").contains("<drawing"));
        assertTrue(!p.containsKey("xl/drawings/drawing1.xml"));
    }

    @Test
    void brokenAndUnknownChartsAreSkipped() throws IOException {
        List<SheetChart> charts = allKinds();
        Map<String, String> p = parts(write(sample(charts)));
        p.put("xl/charts/chart1.xml", "<c:chartSpace xmlns:c=\"x\"><c:chart><c:plotArea><c:barChart>");
        p.put("xl/charts/chart2.xml", p.get("xl/charts/chart2.xml").replace("barChart", "surfaceChart"));
        p.put("xl/charts/chart3.xml", p.get("xl/charts/chart3.xml").replace("$A$7", "$A$x"));
        p.put("xl/drawings/_rels/drawing1.xml.rels",
                p.get("xl/drawings/_rels/drawing1.xml.rels").replace("chart4.xml", "missing.xml"));
        Workbook back = Workbook.read(new ByteArrayInputStream(zip(p)), Workbook.Format.XLSX);
        assertEquals(charts.subList(4, 6), back.getSheet(0).getCharts());
        assertEquals("North", back.getSheet(0).getCellValue(0, 1));

        p.put("xl/drawings/drawing1.xml", "<xdr:wsDr xmlns:xdr=\"x\"><xdr:twoCellAnchor><xdr:from><xdr:col>");
        back = Workbook.read(new ByteArrayInputStream(zip(p)), Workbook.Format.XLSX);
        assertTrue(back.getSheet(0).getCharts().isEmpty());
    }
}
