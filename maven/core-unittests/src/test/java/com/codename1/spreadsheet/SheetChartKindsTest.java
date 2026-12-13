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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The chart kinds past the first five, stacking, trendlines and data labels, written to an
/// Excel file and read back.
class SheetChartKindsTest {
    private static Workbook sample(List<SheetChart> charts) {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Data");
        s.setCellValue(0, 0, "Month");
        s.setCellValue(0, 1, "North");
        s.setCellValue(0, 2, "South");
        s.setCellValue(0, 3, "Share");
        for (int r = 1; r < 6; r++) {
            s.setCellValue(r, 0, "M" + r);
            s.setCellValue(r, 1, Double.valueOf(r * 3));
            s.setCellValue(r, 2, Double.valueOf(r * 2));
            s.setCellValue(r, 3, Double.valueOf(r));
        }
        s.setCharts(charts);
        return book;
    }

    private static List<SheetChart> kinds() {
        List<SheetChart> list = new ArrayList<SheetChart>();
        list.add(new SheetChart(SheetChart.AREA, 0, 0, 5, 2));
        list.add(new SheetChart(SheetChart.COLUMN, 0, 0, 5, 2).withGrouping(SheetChart.STACKED));
        list.add(new SheetChart(SheetChart.BAR, 0, 0, 5, 2).withGrouping(SheetChart.PERCENT_STACKED));
        list.add(new SheetChart(SheetChart.AREA, 0, 0, 5, 2).withGrouping(SheetChart.PERCENT_STACKED));
        list.add(new SheetChart(SheetChart.LINE, 0, 0, 5, 2).withGrouping(SheetChart.STACKED));
        list.add(new SheetChart(SheetChart.COMBO, 0, 0, 5, 3).withTitle("Sales and share")
                .withSecondaryAxis(true));
        list.add(new SheetChart(SheetChart.BUBBLE, 1, 1, 5, 3));
        list.add(new SheetChart(SheetChart.RADAR, 0, 0, 5, 2));
        list.add(new SheetChart(SheetChart.HISTOGRAM, 1, 1, 5, 1));
        list.add(new SheetChart(SheetChart.LINE, 0, 0, 5, 1).withTrendline(SheetChart.TREND_LINEAR, 2));
        list.add(new SheetChart(SheetChart.SCATTER, 1, 1, 5, 2).withTrendline(SheetChart.TREND_EXPONENTIAL, 2));
        list.add(new SheetChart(SheetChart.COLUMN, 0, 0, 5, 1).withTrendline(SheetChart.TREND_MOVING_AVERAGE, 3)
                .withDataLabels(true));
        list.add(new SheetChart(SheetChart.PIE, 0, 0, 5, 1).withDataLabels(true));
        list.add(new SheetChart(SheetChart.BAR, 0, 0, 5, 1).withLegend(false));
        list.add(new SheetChart(SheetChart.COMBO, 0, 0, 5, 3));
        return list;
    }

    private static byte[] write(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    @Test
    void everyKindAndOptionRoundTrips() throws IOException {
        List<SheetChart> charts = kinds();
        byte[] file = write(sample(charts));
        Workbook back = Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX);
        assertEquals(charts, back.getSheet(0).getCharts());
        assertEquals(charts, Workbook.read(new ByteArrayInputStream(write(back)), Workbook.Format.XLSX)
                .getSheet(0).getCharts());
    }

    @Test
    void writesTheDrawingMlExcelReads() throws IOException {
        byte[] file = write(sample(kinds()));
        String area = SpillingFunctionsTest.entry(file, "xl/charts/chart1.xml");
        assertTrue(area.contains("<c:areaChart><c:grouping val=\"standard\"/>"), area);
        String stacked = SpillingFunctionsTest.entry(file, "xl/charts/chart2.xml");
        assertTrue(stacked.contains("<c:grouping val=\"stacked\"/>") && stacked.contains("<c:overlap val=\"100\"/>"));
        assertTrue(SpillingFunctionsTest.entry(file, "xl/charts/chart3.xml")
                .contains("<c:grouping val=\"percentStacked\"/>"));
        String combo = SpillingFunctionsTest.entry(file, "xl/charts/chart6.xml");
        assertTrue(combo.contains("</c:barChart><c:lineChart>"), combo);
        assertTrue(combo.contains("<c:axPos val=\"r\"/><c:crossAx val=\"3\"/><c:crosses val=\"max\"/>"), combo);
        // a combo without a secondary axis: the line shares the primary pair
        String shared = SpillingFunctionsTest.entry(file, "xl/charts/chart15.xml");
        assertTrue(shared.contains("</c:barChart><c:lineChart>") && !shared.contains("<c:axId val=\"3\"/>"), shared);
        String bubble = SpillingFunctionsTest.entry(file, "xl/charts/chart7.xml");
        assertTrue(bubble.contains("<c:bubbleSize><c:numRef><c:f>'Data'!$D$2:$D$6</c:f>"), bubble);
        assertTrue(SpillingFunctionsTest.entry(file, "xl/charts/chart8.xml").contains("<c:radarChart>"));
        String trend = SpillingFunctionsTest.entry(file, "xl/charts/chart12.xml");
        assertTrue(trend.contains("<c:dLbls>") && trend.indexOf("<c:dLbls>") < trend.indexOf("<c:trendline>")
                && trend.contains("<c:trendlineType val=\"movingAvg\"/><c:period val=\"3\"/>")
                && trend.indexOf("</c:trendline>") < trend.indexOf("<c:cat>"), trend);
    }

    @Test
    void histogramIsAnOfficeChartexWithAColumnFallback() throws IOException {
        List<SheetChart> one = new ArrayList<SheetChart>();
        one.add(new SheetChart(SheetChart.HISTOGRAM, 0, 1, 5, 1).withTitle("Spread"));
        byte[] file = write(sample(one));
        String ex = SpillingFunctionsTest.entry(file, "xl/charts/chartEx1.xml");
        assertTrue(ex.contains("<cx:chartSpace") && ex.contains("<cx:binning")
                && ex.contains("<cx:f>'Data'!B2:B6</cx:f>") && ex.contains("<a:t>Spread</a:t>"), ex);
        String drawing = SpillingFunctionsTest.entry(file, "xl/drawings/drawing1.xml");
        assertTrue(drawing.indexOf("<mc:Choice") < drawing.indexOf("<cx:chart ")
                && drawing.indexOf("<cx:chart ") < drawing.indexOf("<mc:Fallback>")
                && drawing.indexOf("<mc:Fallback>") < drawing.indexOf("<c:chart "), drawing);
        assertTrue(SpillingFunctionsTest.entry(file, "[Content_Types].xml")
                .contains("/xl/charts/chartEx1.xml\" ContentType=\"application/vnd.ms-office.chartex+xml\""));
        assertTrue(SpillingFunctionsTest.entry(file, "xl/drawings/_rels/drawing1.xml.rels")
                .contains("relationships/chartEx\" Target=\"../charts/chartEx1.xml\""));
        // read from the chartex part alone: the fallback carries no histogram mark
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(file));
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(out);
        byte[] buf = new byte[8192];
        for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            byte[] data = b.toByteArray();
            if ("xl/charts/chart1.xml".equals(e.getName())) {
                String c = new String(data, "UTF-8");
                int at = c.indexOf("<c:extLst>");
                data = (c.substring(0, at) + c.substring(c.indexOf("</c:extLst>") + 11)).getBytes("UTF-8");
            }
            z.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
            z.write(data);
            z.closeEntry();
        }
        z.close();
        Workbook back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
        assertEquals(one, back.getSheet(0).getCharts());
    }
}
