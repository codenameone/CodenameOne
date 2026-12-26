/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.chart.Series;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.ui.chart.series.ErrorBarSeries;
import com.codename1.ui.chart.series.LineSeries;
import com.codename1.ui.chart.series.PieSeries;
import com.codename1.ui.chart.series.ScatterSeries;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// PowerPoint chart details beyond the data -- legend place, data labels, axis scale,
/// titles and gridlines, pie point colors and bubble sizes -- are read and drawn.
class ChartParityTest extends UITestBase {
    private static final String NS = " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
            + " xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
            + " xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"";
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";

    private static String rel(String id, String type, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + R + type + "\" Target=\"" + target + "\"/>";
    }

    private static String rels(String body) {
        return "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + body + "</Relationships>";
    }

    private static ChartElement read(String chartXml) throws IOException {
        String slide = "<p:sld" + NS + "><p:cSld><p:spTree><p:nvGrpSpPr/><p:grpSpPr/>"
                + "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"8\" name=\"Chart\"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>"
                + "<p:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"3810000\" cy=\"2540000\"/></p:xfrm>"
                + "<a:graphic><a:graphicData uri=\"c\"><c:chart r:id=\"rIdC\"/></a:graphicData></a:graphic></p:graphicFrame>"
                + "</p:spTree></p:cSld></p:sld>";
        String[] parts = {"[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>",
            "_rels/.rels", rels(rel("rId1", "officeDocument", "ppt/presentation.xml")),
            "ppt/presentation.xml", "<p:presentation" + NS + "><p:sldIdLst><p:sldId id=\"256\" r:id=\"rId2\"/></p:sldIdLst>"
                + "<p:sldSz cx=\"12192000\" cy=\"6858000\"/></p:presentation>",
            "ppt/_rels/presentation.xml.rels", rels(rel("rId2", "slide", "slides/slide1.xml")),
            "ppt/slides/slide1.xml", slide,
            "ppt/slides/_rels/slide1.xml.rels", rels(rel("rIdC", "chart", "../charts/chart1.xml")),
            "ppt/charts/chart1.xml", "<c:chartSpace" + NS + "><c:chart>" + chartXml + "</c:chart></c:chartSpace>"};
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i < parts.length; i += 2) {
            z.putNextEntry(new ZipEntry(parts[i]));
            z.write(parts[i + 1].getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        Presentation p = PptxReader.read(new ByteArrayInputStream(bo.toByteArray()));
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof ChartElement) {
                return (ChartElement) e;
            }
        }
        throw new AssertionError("no chart read");
    }

    private static String nums(double... v) {
        StringBuilder sb = new StringBuilder("<c:numRef><c:numCache><c:ptCount val=\"" + v.length + "\"/>");
        for (int i = 0; i < v.length; i++) {
            sb.append("<c:pt idx=\"").append(i).append("\"><c:v>").append(v[i]).append("</c:v></c:pt>");
        }
        return sb.append("</c:numCache></c:numRef>").toString();
    }

    private static String fill(String rgb) {
        return "<c:spPr><a:solidFill><a:srgbClr val=\"" + rgb + "\"/></a:solidFill></c:spPr>";
    }

    private static String title(String t) {
        return "<c:title><c:tx><c:rich><a:p><a:r><a:t>" + t + "</a:t></a:r></a:p></c:rich></c:tx></c:title>";
    }

    // a red two-point column chart with the given extra series, type and plot markup
    private static String column(String inType, String axes, String after) {
        return "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/>" + fill("FF0000") + "<c:val>" + nums(10, 20) + "</c:val></c:ser>"
                + inType + "</c:barChart>" + axes + "</c:plotArea>" + after;
    }

    private static Image draw(ChartElement c) {
        return SlideRenderer.chartImage(c, 900, 600);
    }

    private static int count(Image img, int rgb) {
        int n = 0;
        for (int p : img.getRGB()) {
            int dr = ((p >> 16) & 0xff) - ((rgb >> 16) & 0xff);
            int dg = ((p >> 8) & 0xff) - ((rgb >> 8) & 0xff);
            int db = (p & 0xff) - (rgb & 0xff);
            if (dr * dr + dg * dg + db * db < 900) {
                n++;
            }
        }
        return n;
    }

    // the right-most column holding a red pixel
    private static int rightmostRed(Image img) {
        int[] px = img.getRGB();
        int w = img.getWidth();
        int best = -1;
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            if (((p >> 16) & 0xff) > 220 && ((p >> 8) & 0xff) < 40 && (p & 0xff) < 40) {
                best = Math.max(best, i % w);
            }
        }
        return best;
    }

    @Test
    void readsAndDrawsLegendPosition() throws IOException {
        // two series, since a legend with one entry is not drawn
        String second = "<c:ser><c:idx val=\"1\"/>" + fill("0000FF") + "<c:val>" + nums(5, 5) + "</c:val></c:ser>";
        ChartElement right = read(column(second, "", "<c:legend><c:legendPos val=\"r\"/></c:legend>"));
        assertEquals(Chart.LEGEND_RIGHT, right.getStyle().legendPosition);
        ChartElement bottom = read(column(second, "", "<c:legend><c:legendPos val=\"b\"/></c:legend>"));
        assertEquals(Chart.LEGEND_BOTTOM, bottom.getStyle().legendPosition);
        // a legend on the right takes width from the plot, so the last red bar ends sooner
        int r = rightmostRed(draw(right));
        int b = rightmostRed(draw(bottom));
        assertTrue(r > 0 && r < b, r + " < " + b);
    }

    @Test
    void readsAndDrawsDataLabels() throws IOException {
        ChartElement on = read(column("<c:dLbls><c:showVal val=\"1\"/></c:dLbls>", "", ""));
        ChartElement off = read(column("<c:dLbls><c:showVal val=\"0\"/></c:dLbls>", "", ""));
        assertTrue(on.getStyle().showValues);
        assertFalse(off.getStyle() != null && off.getStyle().showValues);
        assertTrue(on.toChart().getSeries().get(0).isShowValues());
        assertFalse(off.toChart().getSeries().get(0).isShowValues());
    }

    @Test
    void readsAndDrawsValueAxisScaleTitlesAndGrid() throws IOException {
        String axes = "<c:catAx><c:axId val=\"1\"/>" + title("Quarter") + "</c:catAx>"
                + "<c:valAx><c:axId val=\"2\"/><c:scaling><c:min val=\"0\"/><c:max val=\"100\"/></c:scaling>"
                + title("Revenue") + "</c:valAx>";
        ChartElement c = read(column("", axes, ""));
        ChartElement.Style s = c.getStyle();
        assertEquals(0.0, s.min.doubleValue(), 0);
        assertEquals(100.0, s.max.doubleValue(), 0);
        assertEquals("Quarter", s.categoryTitle);
        assertEquals("Revenue", s.valueTitle);
        assertEquals(Boolean.FALSE, s.grid);
        Chart chart = c.toChart();
        assertEquals("Revenue", chart.getYAxis().getTitle());
        assertFalse(chart.getYAxis().isGridVisible());
        // scaled to 100 the bars of 10 and 20 are far shorter than scaled to their data
        ChartElement auto = read(column("", "<c:catAx/><c:valAx><c:majorGridlines/></c:valAx>", ""));
        assertEquals(Boolean.TRUE, auto.getStyle().grid);
        assertTrue(count(draw(c), 0xff0000) * 2 < count(draw(auto), 0xff0000));
    }

    @Test
    void readsAndDrawsPiePointColors() throws IOException {
        String pie = "<c:plotArea><c:pieChart><c:ser><c:idx val=\"0\"/>"
                + "<c:dPt><c:idx val=\"1\"/>" + fill("00FF00") + "</c:dPt>"
                + "<c:val>" + nums(1, 1, 1) + "</c:val></c:ser></c:pieChart></c:plotArea>";
        ChartElement c = read(pie);
        int[] pc = c.getStyle().pointColors;
        assertNotNull(pc);
        assertEquals(-1, pc[0]);
        assertEquals(0x00ff00, pc[1]);
        PieSeries drawn = (PieSeries) c.toChart().getSeries().get(0);
        assertEquals(0x00ff00, drawn.getColor(1) & 0xffffff);
        assertFalse((drawn.getColor(0) & 0xffffff) == 0x00ff00);
    }

    @Test
    void readsAndDrawsBubbleSizes() throws IOException {
        String bubble = "<c:plotArea><c:bubbleChart><c:ser><c:idx val=\"0\"/>" + fill("0000FF")
                + "<c:xVal>" + nums(1, 2) + "</c:xVal><c:yVal>" + nums(1, 2) + "</c:yVal>"
                + "<c:bubbleSize>" + nums(1, 50) + "</c:bubbleSize></c:ser></c:bubbleChart></c:plotArea>";
        ChartElement c = read(bubble);
        assertEquals(50.0, c.getStyle().bubbleSizes[0][1], 0);
        ScatterSeries drawn = (ScatterSeries) c.toChart().getSeries().get(0);
        assertEquals(50.0, drawn.getSize(1), 0);
    }

    @Test
    void styleSurvivesCopiesAndCountsInEquality() throws IOException {
        ChartElement c = read(column("", "", "<c:legend><c:legendPos val=\"t\"/></c:legend>"));
        ChartElement moved = (ChartElement) c.withTransform(5, 5, 100, 100, 0, false, false);
        assertEquals(Chart.LEGEND_TOP, moved.getStyle().legendPosition);
        assertFalse(c.equals(c.withStyle(null)));
        assertNull(read(column("", "", "")).getStyle().pointColors);
    }

    // a bar group on axes 1/2 and a line group on axes 1/3, with value axes 2 and 3
    private static String combo(String valAx2, String valAx3) {
        return "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/>" + fill("FF0000") + "<c:val>" + nums(10, 20) + "</c:val></c:ser>"
                + "<c:axId val=\"1\"/><c:axId val=\"2\"/></c:barChart>"
                + "<c:lineChart><c:grouping val=\"standard\"/>"
                + "<c:ser><c:idx val=\"1\"/>" + fill("0000FF") + "<c:val>" + nums(1000, 3000) + "</c:val></c:ser>"
                + "<c:axId val=\"1\"/><c:axId val=\"3\"/></c:lineChart>"
                + "<c:catAx><c:axId val=\"1\"/></c:catAx>"
                + "<c:valAx><c:axId val=\"2\"/>" + valAx2 + "</c:valAx>"
                + "<c:valAx><c:axId val=\"3\"/>" + valAx3 + "</c:valAx></c:plotArea>";
    }

    @Test
    void readsComboChartWithSecondaryAxis() throws IOException {
        ChartElement c = read(combo("", "<c:scaling><c:max val=\"5000\"/></c:scaling>"
                + "<c:axPos val=\"r\"/>" + title("Revenue")));
        Chart ch = c.toChart();
        assertEquals(2, ch.getSeries().size());
        Series bar = ch.getSeries().get(0);
        Series line = ch.getSeries().get(1);
        assertTrue(bar instanceof BarSeries);
        assertTrue(line instanceof LineSeries, String.valueOf(line));
        assertFalse(bar.isSecondaryAxis());
        assertTrue(line.isSecondaryAxis());
        assertNotNull(ch.getSecondaryYAxis());
        assertEquals("Revenue", ch.getSecondaryYAxis().getTitle());
        // the bars still draw against the primary axis (the test graphics draws no lines)
        assertTrue(count(draw(c), 0xFF0000) > 100);
    }

    @Test
    void readsAxisNumberFormatAndMajorUnit() throws IOException {
        ChartElement c = read(column("<c:axId val=\"1\"/><c:axId val=\"2\"/>",
                "<c:catAx><c:axId val=\"1\"/></c:catAx><c:valAx><c:axId val=\"2\"/>"
                + "<c:numFmt formatCode=\"&quot;$&quot;#,##0.00\" sourceLinked=\"0\"/>"
                + "<c:majorUnit val=\"5\"/></c:valAx>", ""));
        Chart ch = c.toChart();
        assertEquals("$1,234.50", ch.getYAxis().format(1234.5, 0));
        ch.getYAxis().setDataBounds(0, 20);
        double[] t = ch.getYAxis().ticks(3);
        assertTrue(t.length >= 4, String.valueOf(t.length));
        assertEquals(5.0, t[1] - t[0], 1e-9);
        ChartElement p = read(column("<c:axId val=\"1\"/><c:axId val=\"2\"/>",
                "<c:catAx><c:axId val=\"1\"/></c:catAx><c:valAx><c:axId val=\"2\"/>"
                + "<c:numFmt formatCode=\"0%\" sourceLinked=\"0\"/></c:valAx>", ""));
        assertEquals("25%", p.toChart().getYAxis().format(0.25, 0));
        assertNull(ChartNumberFormat.parse("General"));
        assertEquals("12K", ChartNumberFormat.parse("#,##0,\"K\"").format(12345, 0));
        assertEquals("-3.0 kg", ChartNumberFormat.parse("0.0 \"kg\"").format(-3, 0));
    }

    @Test
    void drawsBarPointColors() throws IOException {
        String dpt = "<c:dPt><c:idx val=\"1\"/>" + fill("00FF00") + "</c:dPt>";
        String xml = "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/>" + fill("FF0000") + dpt + "<c:val>" + nums(10, 20)
                + "</c:val></c:ser></c:barChart></c:plotArea>";
        Image img = draw(read(xml));
        assertTrue(count(img, 0x00FF00) > 100, "the second bar is green");
        assertTrue(count(img, 0xFF0000) > 100, "the first bar stays red");
    }

    @Test
    void readsDataLabelPositionAndCategoryLabels() throws IOException {
        String lbl = "<c:dLbls><c:dLblPos val=\"inEnd\"/><c:showVal val=\"1\"/>"
                + "<c:showCatName val=\"1\"/></c:dLbls>";
        String xml = "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/>" + fill("FF0000") + lbl
                + "<c:cat><c:strRef><c:strCache><c:ptCount val=\"2\"/><c:pt idx=\"0\"><c:v>North</c:v></c:pt>"
                + "<c:pt idx=\"1\"><c:v>South</c:v></c:pt></c:strCache></c:strRef></c:cat>"
                + "<c:val>" + nums(10, 20) + "</c:val></c:ser></c:barChart></c:plotArea>";
        Series s = read(xml).toChart().getSeries().get(0);
        assertTrue(s instanceof ChartElement.SlideBarSeries);
        ChartElement.SlideBarSeries b = (ChartElement.SlideBarSeries) s;
        assertEquals(BarSeries.LABELS_INSIDE, b.getLabelPosition());
        assertTrue(b.isShowValues());
        assertEquals("South, 20", b.formatLabel(null, 1, 20));
        String pie = "<c:plotArea><c:pieChart><c:ser><c:idx val=\"0\"/>"
                + "<c:dLbls><c:dLblPos val=\"ctr\"/><c:showPercent val=\"1\"/></c:dLbls>"
                + "<c:val>" + nums(1, 2) + "</c:val></c:ser></c:pieChart></c:plotArea>";
        PieSeries p = (PieSeries) read(pie).toChart().getSeries().get(0);
        assertEquals(PieSeries.LABELS_INSIDE, p.getLabelMode());
    }

    @Test
    void drawsGradientSeriesFill() throws IOException {
        String grad = "<c:spPr><a:gradFill><a:gsLst><a:gs pos=\"0\"><a:srgbClr val=\"FF0000\"/></a:gs>"
                + "<a:gs pos=\"100000\"><a:srgbClr val=\"0000FF\"/></a:gs></a:gsLst>"
                + "<a:lin ang=\"5400000\"/></a:gradFill></c:spPr>";
        String xml = "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/>" + grad + "<c:val>" + nums(10, 20)
                + "</c:val></c:ser></c:barChart></c:plotArea>";
        ChartElement c = read(xml);
        BarSeries b = (BarSeries) c.toChart().getSeries().get(0);
        assertEquals(0xFF0000, b.getColor() & 0xffffff);
        assertEquals(0x0000FF, b.getGradientColor());
        // the bars run from red at the top to blue at the base
        Image img = draw(c);
        assertTrue(count(img, 0xFF0000) > 10, "red end");
        assertTrue(count(img, 0x0000FF) > 10, "blue end");
    }

    @Test
    void readsTrendlinesAndErrorBars() throws IOException {
        String extra = "<c:trendline><c:trendlineType val=\"linear\"/></c:trendline>"
                + "<c:trendline><c:trendlineType val=\"movingAvg\"/><c:period val=\"2\"/></c:trendline>"
                + "<c:trendline><c:trendlineType val=\"exp\"/></c:trendline>"
                + "<c:errBars><c:errDir val=\"y\"/><c:errBarType val=\"both\"/>"
                + "<c:errValType val=\"percentage\"/><c:val val=\"10\"/></c:errBars>";
        String xml = "<c:plotArea><c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/>"
                + "<c:ser><c:idx val=\"0\"/><c:tx><c:v>S</c:v></c:tx>" + fill("FF0000") + extra
                + "<c:val>" + nums(1, 3, 2, 4) + "</c:val></c:ser></c:barChart></c:plotArea>";
        java.util.List<Series> all = read(xml).toChart().getSeries();
        assertEquals(5, all.size());
        LineSeries lin = (LineSeries) all.get(1);
        assertEquals("Linear (S)", lin.getName());
        assertEquals(1.3, lin.getY(0), 1e-9);
        assertEquals(3.7, lin.getY(3), 1e-9);
        LineSeries avg = (LineSeries) all.get(2);
        assertTrue(Double.isNaN(avg.getY(0)));
        assertEquals(2.5, avg.getY(2), 1e-9);
        assertEquals(3.0, avg.getY(3), 1e-9);
        ErrorBarSeries e = (ErrorBarSeries) all.get(4);
        assertEquals(0.9, e.getLow(0), 1e-9);
        assertEquals(4.4, e.getHigh(3), 1e-9);
        // an exponential fit through an exact doubling series reproduces it
        String dbl = "<c:plotArea><c:lineChart><c:grouping val=\"standard\"/><c:ser><c:idx val=\"0\"/>"
                + "<c:trendline><c:trendlineType val=\"exp\"/></c:trendline>"
                + "<c:val>" + nums(2, 4, 8, 16) + "</c:val></c:ser></c:lineChart></c:plotArea>";
        LineSeries ex = (LineSeries) read(dbl).toChart().getSeries().get(1);
        assertEquals(16, ex.getY(3), 1e-6);
        assertEquals(2, ex.getY(0), 1e-6);
    }

    @Test
    void readsExplodedPieSlices() throws IOException {
        String xml = "<c:plotArea><c:pieChart><c:ser><c:idx val=\"0\"/><c:explosion val=\"10\"/>"
                + "<c:dPt><c:idx val=\"2\"/><c:explosion val=\"40\"/></c:dPt>"
                + "<c:val>" + nums(1, 2, 3) + "</c:val></c:ser></c:pieChart></c:plotArea>";
        PieSeries p = (PieSeries) read(xml).toChart().getSeries().get(0);
        assertEquals(0.1f, p.getExplosion(0), 1e-6);
        assertEquals(0.1f, p.getExplosion(1), 1e-6);
        assertEquals(0.4f, p.getExplosion(2), 1e-6);
        assertEquals(0f, p.getExplosion(3), 1e-6);
    }
}
