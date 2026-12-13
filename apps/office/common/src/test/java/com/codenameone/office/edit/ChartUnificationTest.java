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

import com.codename1.presentation.ChartElement;
import com.codename1.presentation.ChartSpec;
import com.codename1.presentation.ChartXml;
import com.codename1.presentation.Fill;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.Theme;
import com.codename1.presentation.Transition;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Image;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.chart.Series;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.wordprocessing.DrawingGraphic;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The same data and options give the same chart in Sheets, Slides and Docs: one structure,
/// one picture, and each editor's file keeps the options.
@CodenameOneTest
public class ChartUnificationTest {
    private static final String[] CATS = {"Q1", "Q2", "Q3", "Q4"};
    private static final String[] NAMES = {"North", "South"};
    private static final double[][] VALUES = {{3, 5, 4, 7}, {2, 2, 6, 3}};

    private static Sheet sheet() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Data");
        s.setCellValue(0, 0, "Quarter");
        for (int i = 0; i < NAMES.length; i++) {
            s.setCellValue(0, i + 1, NAMES[i]);
        }
        for (int r = 0; r < CATS.length; r++) {
            s.setCellValue(r + 1, 0, CATS[r]);
            for (int i = 0; i < NAMES.length; i++) {
                s.setCellValue(r + 1, i + 1, Double.valueOf(VALUES[i][r]));
            }
        }
        return s;
    }

    // the options under test; a stacked chart carries no trendline in any Office format
    private static int grouping = ChartSpec.STACKED;
    private static int trend = ChartSpec.TREND_LINEAR;

    private static SheetChart sheetChart() {
        return new SheetChart(SheetChart.COLUMN, 0, 0, CATS.length, NAMES.length).withTitle("Sales")
                .withGrouping(grouping).withTrendline(trend, 2)
                .withDataLabels(true);
    }

    private static ChartSpec slideSpec() {
        return new ChartSpec(ChartElement.COLUMN).setData(CATS, NAMES, VALUES).setTitle("Sales")
                .setGrouping(grouping).setTrendline(trend, 2)
                .setDataLabels(true);
    }

    private static DrawingGraphic docChart() {
        StringBuilder t = new StringBuilder("Quarter");
        for (String n : NAMES) {
            t.append('\t').append(n);
        }
        for (int r = 0; r < CATS.length; r++) {
            t.append('\n').append(CATS[r]);
            for (double[] v : VALUES) {
                t.append('\t').append((int) v[r]);
            }
        }
        return DrawingGraphic.chart("column", "Sales", t.toString(),
                DrawingGraphic.flagsOf(slideSpec()));
    }

    private static List<Chart> threeEditors() {
        List<Chart> out = new ArrayList<Chart>();
        out.add(SheetCharts.spec(sheet(), sheetChart()).toChart());
        out.add(slideSpec().toChart());
        out.add(docChart().toChartSpec().toChart());
        return out;
    }

    // the chart's structure: series class, name, values shown, stack group
    private static String structure(Chart c) {
        StringBuilder b = new StringBuilder(String.valueOf(c.getTitle()));
        for (Series s : c.getSeries()) {
            b.append('|').append(s.getClass().getName()).append(':').append(s.getName())
                    .append(':').append(s.isShowValues());
            if (s instanceof BarSeries) {
                b.append(':').append(((BarSeries) s).getStackGroup());
            }
        }
        return b.toString();
    }

    @Test
    public void sameStructureInEveryEditor() {
        grouping = ChartSpec.STACKED;
        List<Chart> c = threeEditors();
        String sheets = structure(c.get(0));
        // two stacked bars, and no trendline on a stack
        assertEquals(2, c.get(0).getSeries().size(), sheets);
        assertTrue(sheets.indexOf(":stack") > 0, sheets);
        assertEquals(sheets, structure(c.get(1)));
        assertEquals(sheets, structure(c.get(2)));
        grouping = ChartSpec.STANDARD;
        c = threeEditors();
        sheets = structure(c.get(0));
        // two bars and a trendline each
        assertEquals(4, c.get(0).getSeries().size(), sheets);
        assertEquals(sheets, structure(c.get(1)));
        assertEquals(sheets, structure(c.get(2)));
        grouping = ChartSpec.STACKED;
    }

    @Test
    public void samePixelsInEveryEditor() {
        List<Chart> c = threeEditors();
        int[] first = null;
        for (Chart chart : c) {
            chart.setWidth(400);
            chart.setHeight(300);
            Image img = Image.createImage(400, 300, 0xffffffff);
            chart.paint(img.getGraphics());
            int[] rgb = img.getRGB();
            if (first == null) {
                first = rgb;
            } else {
                assertArrayEquals(first, rgb);
            }
        }
    }

    @Test
    public void everyEditorsFileKeepsTheOptions() throws Exception {
        grouping = ChartSpec.STACKED;
        roundTrips();
        grouping = ChartSpec.STANDARD;
        roundTrips();
        grouping = ChartSpec.STACKED;
    }

    private void roundTrips() throws Exception {
        int expectTrend = grouping == ChartSpec.STANDARD ? trend : ChartSpec.TREND_NONE;
        // Sheets: XLSX
        Sheet s = sheet();
        List<SheetChart> charts = new ArrayList<SheetChart>();
        charts.add(sheetChart());
        s.setCharts(charts);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        s.getWorkbook().write(out, Workbook.Format.XLSX);
        Workbook back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
        SheetChart sc = back.getSheet(0).getCharts().get(0);
        assertEquals(grouping, sc.getGrouping());
        assertEquals(expectTrend, sc.getTrendline());
        assertTrue(sc.isDataLabels());
        // Docs: the drawing source every format stores
        DrawingGraphic d = DrawingGraphic.decode(docChart().encode());
        ChartSpec ds = d.toChartSpec();
        assertEquals(grouping, ds.getGrouping());
        assertEquals(trend, ds.getTrendline());
        assertTrue(ds.isDataLabels());
        // Slides: PPTX
        assertEquals(structure(slideSpec().toChart()),
                structure(pptxBack(slideSpec().toElement("c", 10, 10, 300, 200))));
    }

    // the chart a PPTX holding `e` reads back as
    private static Chart pptxBack(ChartElement e) throws Exception {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(e);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, els, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null);
        Presentation back = Presentation.read(p.toBytes(Presentation.Format.PPTX));
        for (SlideElement s : back.getSlides().get(0).elements) {
            if (s instanceof ChartElement) {
                Chart c = ((ChartElement) s).toChart();
                c.setAnimationDuration(0);
                return c;
            }
        }
        throw new AssertionError("no chart read back");
    }

    // one c:chartSpace, read by the reader XLSX and PPTX share: a column plot with a line plot
    // on a second value axis, a title, a legend, labels and a moving average
    private static final String COMBO_SPACE = "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\""
            + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><c:chart>"
            + "<c:title><c:tx><c:rich><a:p><a:r><a:t>Sales</a:t></a:r></a:p></c:rich></c:tx></c:title>"
            + "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"stacked\"/>"
            + "<c:ser><c:idx val=\"0\"/><c:tx><c:strRef><c:f>Sheet1!$B$1</c:f></c:strRef></c:tx>"
            + "<c:dLbls><c:showVal val=\"1\"/></c:dLbls>"
            + "<c:trendline><c:trendlineType val=\"movingAvg\"/><c:period val=\"3\"/></c:trendline>"
            + "<c:cat><c:strRef><c:f>Sheet1!$A$2:$A$5</c:f></c:strRef></c:cat>"
            + "<c:val><c:numRef><c:f>Sheet1!$B$2:$B$5</c:f></c:numRef></c:val></c:ser>"
            + "<c:axId val=\"1\"/><c:axId val=\"2\"/></c:barChart>"
            + "<c:lineChart><c:grouping val=\"standard\"/><c:ser><c:idx val=\"1\"/>"
            + "<c:tx><c:v>Plan</c:v></c:tx>"
            + "<c:val><c:numRef><c:f>Sheet1!$C$2:$C$5</c:f></c:numRef></c:val></c:ser>"
            + "<c:axId val=\"1\"/><c:axId val=\"3\"/></c:lineChart></c:plotArea>"
            + "<c:legend><c:legendPos val=\"b\"/></c:legend></c:chart></c:chartSpace>";

    @Test
    public void oneChartSpaceReaderForEveryFormat() throws Exception {
        ChartXml.Space s = ChartXml.read(COMBO_SPACE.getBytes("UTF-8"));
        assertEquals(ChartElement.COLUMN, s.getKind());
        assertTrue(s.isCombo());
        assertEquals("stacked", s.getGrouping());
        assertEquals("Sales", s.getTitle());
        assertTrue(s.isLegend());
        assertTrue(s.isValues());
        assertEquals("movingAvg", s.getTrendType());
        assertEquals(3, s.getTrendPeriod());
        assertFalse(s.isHorizontal());
        assertEquals(2, s.getPlots().size());
        assertEquals(1, s.getNameFormulas().size());
        assertEquals(3, s.getDataFormulas().size());
    }
}
