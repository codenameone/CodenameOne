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
package com.codename1.presentation;

import com.codename1.impl.office.Rgb;
import com.codename1.impl.xml.XmlOut;
import com.codename1.ui.chart.View3D;
import java.io.IOException;

/// A DrawingML chart part (`ppt/charts/chartN.xml`) for the PPTX writer. Categories and
/// values are written as literal caches (`c:strLit`, `c:numLit`), so the part needs no
/// embedded workbook.
final class PptxChart {
    private PptxChart() {
    }

    /// The chartex namespace of `cx:chartSpace` ([MS-ODRAWXML] 2.24).
    static final String CX_NS = "http://schemas.microsoft.com/office/drawing/2014/chartex";
    /// The namespace an `mc:Choice` requires for a histogram, as Office writes it.
    static final String CX1_NS = "http://schemas.microsoft.com/office/drawing/2015/9/8/chartex";
    static final String CHARTEX_REL = "http://schemas.microsoft.com/office/2014/relationships/chartEx";
    static final String CHARTEX_TYPE = "application/vnd.ms-office.chartex+xml";

    /// A histogram as a chartex part: one `cx:data` of literal samples per series, each
    /// series laid out as `clusteredColumn` and binned by `cx:binning`.
    static void writeHistogram(XmlOut x, ChartElement c) throws IOException {
        x.raw("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<cx:chartSpace xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                + " xmlns:r=\"" + PptxWriter.NS_R + "\" xmlns:cx=\"" + CX_NS + "\"><cx:chartData>");
        int n = c.seriesCount();
        for (int i = 0; i < n; i++) {
            double[] v = c.values(i);
            x.raw("<cx:data").attr("id", i).raw("><cx:numDim type=\"val\"><cx:lvl")
                    .attr("ptCount", v.length).raw(" formatCode=\"General\">");
            for (int j = 0; j < v.length; j++) {
                if (!Double.isNaN(v[j]) && !Double.isInfinite(v[j])) {
                    x.raw("<cx:pt").attr("idx", j).raw(">").raw(String.valueOf(v[j])).raw("</cx:pt>");
                }
            }
            x.raw("</cx:lvl></cx:numDim></cx:data>");
        }
        x.raw("</cx:chartData><cx:chart>");
        if (c.title != null && c.title.length() > 0) {
            x.raw("<cx:title pos=\"t\" align=\"ctr\" overlay=\"0\"><cx:tx><cx:rich><a:bodyPr/><a:p><a:r><a:t>")
                    .text(c.title, false).raw("</a:t></a:r></a:p></cx:rich></cx:tx></cx:title>");
        }
        x.raw("<cx:plotArea><cx:plotAreaRegion>");
        for (int i = 0; i < n; i++) {
            x.raw("<cx:series layoutId=\"clusteredColumn\"").attr("uniqueId",
                    "{00000000-0001-0000-0000-00000000000" + Integer.toHexString(i % 16) + "}")
                    .raw("><cx:tx><cx:txData><cx:v>").text(name(c.seriesName(i), i), false)
                    .raw("</cx:v></cx:txData></cx:tx>");
            int col = c.seriesColor(i);
            if (col >= 0) {
                x.raw("<cx:spPr><a:solidFill><a:srgbClr val=\"").raw(Rgb.hex(col))
                        .raw("\"/></a:solidFill></cx:spPr>");
            }
            x.raw("<cx:dataId").attr("val", i)
                    .raw("/><cx:layoutPr><cx:binning intervalClosed=\"r\"/></cx:layoutPr></cx:series>");
        }
        x.raw("</cx:plotAreaRegion><cx:axis id=\"0\"><cx:catScaling gapWidth=\"0\"/><cx:tickLabels/></cx:axis>"
                + "<cx:axis id=\"1\"><cx:valScaling/><cx:majorGridlines/><cx:tickLabels/></cx:axis></cx:plotArea>");
        if (c.legend) {
            x.raw("<cx:legend pos=\"t\" align=\"ctr\" overlay=\"0\"/>");
        }
        x.raw("</cx:chart></cx:chartSpace>");
    }

    static void write(XmlOut x, ChartElement c) throws IOException {
        x.raw("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\""
                + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                + " xmlns:r=\"" + PptxWriter.NS_R + "\">"
                + "<c:roundedCorners val=\"0\"/><c:chart>");
        boolean titled = c.title != null && c.title.length() > 0;
        if (titled) {
            x.raw("<c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>")
                    .text(c.title, false)
                    .raw("</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title>");
        }
        x.raw("<c:autoTitleDeleted").attr("val", titled ? "0" : "1").raw("/>");
        boolean d3 = c.is3D();
        if (d3) {
            View3D v = c.view3D;
            x.raw("<c:view3D><c:rotX").attr("val", v.rotX).raw("/><c:rotY").attr("val", v.rotY)
                    .raw("/><c:depthPercent").attr("val", v.depthPercent)
                    .raw("/><c:rAngAx").attr("val", v.rightAngleAxes ? "1" : "0")
                    .raw("/><c:perspective").attr("val", v.perspective).raw("/></c:view3D>");
        }
        x.raw("<c:plotArea><c:layout/>");
        String k = c.kind;
        boolean axes = true;
        if (ChartElement.PIE.equals(k) || ChartElement.DOUGHNUT.equals(k)) {
            axes = false;
            if (d3) {
                x.raw("<c:pie3DChart><c:varyColors val=\"1\"/>");
                series(x, c, false, false, false);
                x.raw("</c:pie3DChart>");
            } else {
                x.raw(ChartElement.PIE.equals(k) ? "<c:pieChart>" : "<c:doughnutChart>");
                x.raw("<c:varyColors val=\"1\"/>");
                series(x, c, false, false, false);
                x.raw("<c:firstSliceAng val=\"0\"/>");
                x.raw(ChartElement.PIE.equals(k) ? "</c:pieChart>"
                        : "<c:holeSize val=\"50\"/></c:doughnutChart>");
            }
        } else if (!d3 && c.getStyle().seriesKinds != null) {
            combo(x, c);
        } else if (d3 && ChartElement.LINE.equals(k)) {
            x.raw("<c:line3DChart>").raw(grouping(c, "standard")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, true, true, false);
            x.raw("<c:gapDepth").attr("val", c.view3D.gapDepth).raw("/>")
                    .raw(axisIds()).raw("<c:axId val=\"3\"/></c:line3DChart>");
        } else if (d3 && ChartElement.AREA.equals(k)) {
            x.raw("<c:area3DChart>").raw(grouping(c, "standard")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, false, false, false);
            x.raw("<c:gapDepth").attr("val", c.view3D.gapDepth).raw("/>")
                    .raw(axisIds()).raw("</c:area3DChart>");
        } else if (d3) {
            boolean bar = ChartElement.BAR.equals(k);
            x.raw("<c:bar3DChart><c:barDir").attr("val", bar ? "bar" : "col").raw("/>")
                    .raw(grouping(c, "clustered")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, false, false, false);
            x.raw("<c:gapWidth val=\"150\"/><c:gapDepth").attr("val", c.view3D.gapDepth)
                    .raw("/><c:shape").attr("val", c.view3D.shape).raw("/>")
                    .raw(axisIds()).raw("</c:bar3DChart>");
        } else if (ChartElement.LINE.equals(k)) {
            x.raw("<c:lineChart>").raw(grouping(c, "standard")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, true, true, false);
            x.raw("<c:marker val=\"1\"/>").raw(axisIds()).raw("</c:lineChart>");
        } else if (ChartElement.AREA.equals(k)) {
            x.raw("<c:areaChart>").raw(grouping(c, "standard")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, false, false, false);
            x.raw(axisIds()).raw("</c:areaChart>");
        } else if (ChartElement.SCATTER.equals(k)) {
            x.raw("<c:scatterChart><c:scatterStyle val=\"lineMarker\"/><c:varyColors val=\"0\"/>");
            series(x, c, true, true, true);
            x.raw(axisIds()).raw("</c:scatterChart>");
        } else if (ChartElement.RADAR.equals(k)) {
            x.raw("<c:radarChart><c:radarStyle val=\"marker\"/><c:varyColors val=\"0\"/>");
            series(x, c, true, false, false);
            x.raw(axisIds()).raw("</c:radarChart>");
        } else {
            boolean bar = ChartElement.BAR.equals(k);
            x.raw("<c:barChart><c:barDir").attr("val", bar ? "bar" : "col").raw("/>")
                    .raw(grouping(c, "clustered")).raw("<c:varyColors val=\"0\"/>");
            series(x, c, false, false, false);
            x.raw("<c:gapWidth val=\"150\"/>");
            if (c.stacked) {
                x.raw("<c:overlap val=\"100\"/>");
            }
            x.raw(axisIds()).raw("</c:barChart>");
        }
        if (axes) {
            boolean bar = ChartElement.BAR.equals(k);
            if (ChartElement.SCATTER.equals(k)) {
                axis(x, "c:valAx", 1, 2, "b", false);
            } else {
                axis(x, "c:catAx", 1, 2, bar ? "l" : "b", false);
            }
            axis(x, "c:valAx", 2, 1, bar ? "b" : "l", true);
            if (!d3 && anySecondary(c)) {
                // the secondary pair: a hidden category axis and a value axis on the right,
                // crossing at the maximum, as Office writes one
                x.raw("<c:catAx><c:axId val=\"3\"/><c:scaling><c:orientation val=\"minMax\"/>"
                        + "</c:scaling><c:delete val=\"1\"/><c:axPos val=\"b\"/>"
                        + "<c:crossAx val=\"4\"/></c:catAx><c:valAx><c:axId val=\"4\"/><c:scaling>"
                        + "<c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/>"
                        + "<c:axPos val=\"r\"/><c:crossAx val=\"3\"/><c:crosses val=\"max\"/></c:valAx>");
            }
            if (d3 && ChartElement.LINE.equals(k)) {
                // a 3D line chart has a series axis, the depth its ribbons stand along
                axis(x, "c:serAx", 3, 1, "b", false);
            }
        }
        x.raw("</c:plotArea>");
        if (c.legend) {
            x.raw("<c:legend><c:legendPos val=\"r\"/><c:overlay val=\"0\"/></c:legend>");
        }
        x.raw("<c:plotVisOnly val=\"1\"/><c:dispBlanksAs val=\"gap\"/></c:chart></c:chartSpace>");
    }

    private static boolean anySecondary(ChartElement c) {
        boolean[] s = c.getStyle().secondary;
        for (int i = 0; s != null && i < s.length && i < c.seriesCount(); i++) {
            if (s[i]) {
                return true;
            }
        }
        return false;
    }

    /// A combo chart: one plot per series kind and axis pair, in the order the kinds first
    /// appear, each holding its own series (with their original indexes).
    private static void combo(XmlOut x, ChartElement c) throws IOException {
        ChartElement.Style st = c.getStyle();
        int n = c.seriesCount();
        boolean[] done = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (done[i]) {
                continue;
            }
            String k = kindAt(c, i);
            boolean sec = secondary(st, i);
            boolean[] which = new boolean[n];
            for (int j = i; j < n; j++) {
                if (!done[j] && k.equals(kindAt(c, j)) && sec == secondary(st, j)) {
                    which[j] = true;
                    done[j] = true;
                }
            }
            String ids = sec ? "<c:axId val=\"3\"/><c:axId val=\"4\"/>" : axisIds();
            if (ChartElement.LINE.equals(k)) {
                x.raw("<c:lineChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>");
                series(x, c, true, true, false, which);
                x.raw("<c:marker val=\"1\"/>").raw(ids).raw("</c:lineChart>");
            } else if (ChartElement.AREA.equals(k)) {
                x.raw("<c:areaChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>");
                series(x, c, false, false, false, which);
                x.raw(ids).raw("</c:areaChart>");
            } else {
                x.raw("<c:barChart><c:barDir").attr("val", ChartElement.BAR.equals(k) ? "bar" : "col")
                        .raw("/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>");
                series(x, c, false, false, false, which);
                x.raw("<c:gapWidth val=\"150\"/>").raw(ids).raw("</c:barChart>");
            }
        }
    }

    private static String kindAt(ChartElement c, int i) {
        String[] k = c.getStyle().seriesKinds;
        String s = k != null && i < k.length && k[i] != null ? k[i] : c.kind;
        return ChartElement.LINE.equals(s) || ChartElement.AREA.equals(s) || ChartElement.BAR.equals(s)
                ? s : ChartElement.COLUMN;
    }

    private static boolean secondary(ChartElement.Style st, int i) {
        return st.secondary != null && i < st.secondary.length && st.secondary[i];
    }

    private static String grouping(ChartElement c, String plain) {
        String g = c.percent ? "percentStacked" : "stacked";
        return "<c:grouping val=\"" + (c.stacked ? g : plain) + "\"/>";
    }

    private static String axisIds() {
        return "<c:axId val=\"1\"/><c:axId val=\"2\"/>";
    }

    private static void axis(XmlOut x, String tag, int id, int cross, String pos, boolean grid)
            throws IOException {
        x.raw("<").raw(tag).raw("><c:axId").attr("val", id).raw("/>")
                .raw("<c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/>")
                .raw("<c:axPos").attr("val", pos).raw("/>");
        if (grid) {
            x.raw("<c:majorGridlines/>");
        }
        x.raw("<c:crossAx").attr("val", cross).raw("/></").raw(tag).raw(">");
    }

    private static void series(XmlOut x, ChartElement c, boolean lineColor, boolean smooth,
            boolean scatter) throws IOException {
        series(x, c, lineColor, smooth, scatter, null);
    }

    private static void series(XmlOut x, ChartElement c, boolean lineColor, boolean smooth,
            boolean scatter, boolean[] which) throws IOException {
        boolean bar = which == null ? ChartElement.COLUMN.equals(c.kind) || ChartElement.BAR.equals(c.kind)
                || c.kind == null : !lineColor && !smooth;
        for (int i = 0; i < c.seriesCount(); i++) {
            if (which != null && !which[i]) {
                continue;
            }
            x.raw("<c:ser><c:idx").attr("val", i).raw("/><c:order").attr("val", i)
                    .raw("/><c:tx><c:v>").text(name(c.seriesName(i), i), false)
                    .raw("</c:v></c:tx>");
            int col = c.seriesColor(i);
            if (col >= 0) {
                String clr = "<a:solidFill><a:srgbClr val=\"" + Rgb.hex(col)
                        + "\"/></a:solidFill>";
                x.raw("<c:spPr>");
                if (lineColor) {
                    x.raw("<a:ln w=\"28575\">").raw(clr).raw("</a:ln>");
                } else {
                    x.raw(clr);
                }
                x.raw("</c:spPr>");
            }
            if (bar) {
                x.raw("<c:invertIfNegative val=\"0\"/>");
            }
            ChartElement.Style st = c.getStyle();
            if (st.showValues) {
                x.raw(ChartXml.dataLabels());
            }
            ChartTrends.Trend[][] tr = st.trends;
            if (tr != null && i < tr.length && tr[i] != null) {
                for (ChartTrends.Trend t : tr[i]) {
                    x.raw(ChartXml.trendline(t.type, t.period));
                }
            }
            double[] v = c.values(i);
            x.raw(scatter ? "<c:xVal>" : "<c:cat>");
            categories(x, c, scatter);
            x.raw(scatter ? "</c:xVal><c:yVal>" : "</c:cat><c:val>");
            x.raw("<c:numLit><c:formatCode>General</c:formatCode><c:ptCount")
                    .attr("val", v.length).raw("/>");
            for (int j = 0; j < v.length; j++) {
                if (!Double.isNaN(v[j]) && !Double.isInfinite(v[j])) {
                    x.raw("<c:pt").attr("idx", j).raw("><c:v>").raw(String.valueOf(v[j]))
                            .raw("</c:v></c:pt>");
                }
            }
            x.raw("</c:numLit>").raw(scatter ? "</c:yVal>" : "</c:val>");
            if (smooth) {
                x.raw("<c:smooth val=\"0\"/>");
            }
            x.raw("</c:ser>");
        }
    }

    private static String name(String n, int i) {
        return n == null ? "Series " + (i + 1) : n;
    }

    private static void categories(XmlOut x, ChartElement c, boolean numeric) throws IOException {
        int n = c.categoryCount();
        double[] nums = numeric ? numbers(c) : null;
        if (nums != null) {
            x.raw("<c:numLit><c:formatCode>General</c:formatCode><c:ptCount").attr("val", n)
                    .raw("/>");
            for (int j = 0; j < n; j++) {
                x.raw("<c:pt").attr("idx", j).raw("><c:v>").raw(String.valueOf(nums[j]))
                        .raw("</c:v></c:pt>");
            }
            x.raw("</c:numLit>");
            return;
        }
        x.raw("<c:strLit><c:ptCount").attr("val", n).raw("/>");
        for (int j = 0; j < n; j++) {
            String s = c.category(j);
            x.raw("<c:pt").attr("idx", j).raw("><c:v>").text(s == null ? "" : s, false)
                    .raw("</c:v></c:pt>");
        }
        x.raw("</c:strLit>");
    }

    private static double[] numbers(ChartElement c) {
        int n = c.categoryCount();
        double[] d = new double[n];
        for (int j = 0; j < n; j++) {
            String s = c.category(j);
            if (s == null || s.length() == 0 || !isNumber(s)) {
                return null;
            }
            d[j] = Double.parseDouble(s.trim());
        }
        return d;
    }

    private static boolean isNumber(String s) {
        String t = s.trim();
        int digits = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch >= '0' && ch <= '9') {
                digits++;
            } else if (ch != '.' && !(i == 0 && ch == '-')) {
                return false;
            }
        }
        return digits > 0 && t.indexOf('.') == t.lastIndexOf('.');
    }
}
