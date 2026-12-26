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

import com.codename1.ui.chart.View3D;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Table;

import java.util.ArrayList;
import java.util.List;

/// Charts and tables for the PowerPoint reader.
final class PptxChartReader {
    private static final int MAX_SERIES = 256;
    private static final int MAX_POINTS = 10000;
    private static final int MAX_ROWS = 1000;
    private static final int MAX_COLUMNS = 64;

    private PptxChartReader() {
    }

    /// A histogram from a chartex part's root (`cx:chartSpace`): each `cx:series` takes the
    /// literal samples of the `cx:data` its `cx:dataId` names. A series that is not binned,
    /// or data held only as a formula, leaves the chart out with a warning.
    static ChartElement histogram(PptxNode space, String id, String name, float x, float y,
            float w, float h, PptxReader r) {
        PptxNode chart = space.child("chart");
        PptxNode region = chart == null ? null : chart.path("plotArea", "plotAreaRegion");
        PptxNode data = space.child("chartData");
        if (region == null || data == null) {
            r.warn("A chartex chart with no plot area was left out");
            return null;
        }
        List<PptxNode> sers = region.all("series");
        List<String> names = new ArrayList<String>();
        List<double[]> values = new ArrayList<double[]>();
        for (PptxNode s : sers) {
            if (s.path("layoutPr", "binning") == null || names.size() >= MAX_SERIES) {
                continue;
            }
            String did = val(s, "dataId");
            PptxNode lvl = null;
            for (PptxNode d : data.all("data")) {
                if (did != null && did.equals(d.attr("id"))) {
                    lvl = d.path("numDim", "lvl");
                }
            }
            if (lvl == null) {
                continue;
            }
            // the points' own indexes size the samples; a missing point stays a gap
            int count = 0;
            for (PptxNode pt : lvl.all("pt")) {
                count = Math.max(count, Math.min(number(pt.attr("idx"), -1) + 1, MAX_POINTS));
            }
            double[] v = new double[count];
            for (int j = 0; j < count; j++) {
                v[j] = Double.NaN;
            }
            for (PptxNode pt : lvl.all("pt")) {
                int i = number(pt.attr("idx"), -1);
                Double d = decimal(pt.text());
                if (i >= 0 && i < count && d != null) {
                    v[i] = d.doubleValue();
                }
            }
            PptxNode tx = s.child("tx");
            String nm = tx == null ? null : tx.allText();
            names.add(nm == null || nm.length() == 0 ? null : nm);
            values.add(v);
        }
        if (values.isEmpty()) {
            r.warn("A chartex chart that is not a histogram with literal data was left out");
            return null;
        }
        String title = null;
        PptxNode t = chart.child("title");
        if (t != null) {
            String s = t.allText();
            title = s.length() == 0 ? null : s;
        }
        return new ChartElement(id, name, ChartElement.HISTOGRAM, x, y, w, h, 0, title, false,
                chart.child("legend") != null, new String[0], names.toArray(new String[names.size()]),
                values.toArray(new double[values.size()][]), null, null, false);
    }

    /// A chart from a chart part's root.
    static ChartElement chart(PptxNode space, String id, String name, float x, float y, float w,
            float h, PptxReader r) {
        ChartXml.Plot p = ChartXml.plot(space);
        if (p == null) {
            r.warn("A chart with no plot area was left out");
            return null;
        }
        if (p.type == null) {
            r.warn("A chart of a kind that cannot be converted was left out");
            return null;
        }
        PptxNode chart = p.chart;
        PptxNode plot = p.area;
        PptxNode type = p.type;
        String tname = p.typeName;
        String kind = p.kind;
        boolean stacked = p.stacked;
        boolean percent = p.percent;
        View3D view = tname.indexOf("3D") >= 0 ? view3D(chart.child("view3D"), type) : null;
        if ("ofPieChart".equals(tname)) {
            r.warn("A " + tname + " was read as a flat " + kind + " chart");
        }
        // a combo chart: bar, line and area groups sharing one plot, each series keeping its kind
        List<PptxNode> sers = p.series;
        List<String> serKinds = p.seriesKinds;
        List<PptxNode> serTypes = p.seriesTypes;
        boolean combo = p.combo;
        int n = Math.min(MAX_SERIES, sers.size());
        String[] names = new String[n];
        double[][] values = new double[n][];
        int[] colors = new int[n];
        boolean anyColor = false;
        String[] cats = new String[0];
        for (int i = 0; i < n; i++) {
            PptxNode s = sers.get(i);
            PptxNode tx = s.child("tx");
            names[i] = tx == null ? null : tx.allText();
            PptxNode val = s.child("val");
            if (val == null) {
                val = s.child("yVal");
            }
            values[i] = numbers(val);
            PptxNode cat = s.child("cat");
            if (cat == null) {
                cat = s.child("xVal");
            }
            if (i == 0 && cat != null) {
                cats = strings(cat, r);
            }
            long c = PptxDrawing.color(s.path("spPr", "solidFill"), r, PptxDrawing.NONE);
            if (c == PptxDrawing.NONE) {
                // a gradient fill: the series takes its first stop's color
                c = PptxDrawing.color(s.path("spPr", "gradFill", "gsLst", "gs"), r,
                        PptxDrawing.NONE);
            }
            if (c != PptxDrawing.NONE) {
                colors[i] = PptxDrawing.rgb(c);
                anyColor = true;
            } else {
                colors[i] = r.theme.color(Theme.ACCENT1 + i % 6);
            }
        }
        String title = null;
        PptxNode t = chart.child("title");
        if (t != null) {
            String s = t.allText();
            title = s.length() == 0 ? null : s;
        }
        ChartElement out = new ChartElement(id, name, kind, x, y, w, h, 0, title, stacked,
                chart.child("legend") != null, cats, names, values, anyColor ? colors : null,
                view, percent);
        ChartElement.Style st = style(chart, plot, type, sers, n, r,
                combo ? serKinds : null, serTypes);
        return st == null ? out : out.withStyle(st);
    }

    /// The presentation details of a chart: the legend's place, data labels, the value
    /// axis' scale, gridlines and title, the category axis' title, a pie's per-point colors
    /// and a bubble chart's sizes. Null when the chart has none of them.
    static ChartElement.Style style(PptxNode chart, PptxNode plot, PptxNode type,
            List<PptxNode> sers, int n, PptxReader r, List<String> serKinds,
            List<PptxNode> serTypes) {
        int legendPos = -1;
        PptxNode legend = chart.child("legend");
        String lp = legend == null ? null : val(legend, "legendPos");
        if (lp != null) {
            if ("t".equals(lp)) {
                legendPos = com.codename1.ui.chart.Chart.LEGEND_TOP;
            } else if ("b".equals(lp)) {
                legendPos = com.codename1.ui.chart.Chart.LEGEND_BOTTOM;
            } else {
                // r, tr and l: the chart library places a side legend on the right only
                legendPos = com.codename1.ui.chart.Chart.LEGEND_RIGHT;
            }
        }
        boolean showValues = shows(type.child("dLbls"));
        for (int i = 0; i < n && !showValues; i++) {
            showValues = shows(sers.get(i).child("dLbls"));
        }
        String labelPos = null;
        boolean showCategory = false;
        for (int i = -1; i < n; i++) {
            PptxNode d = i < 0 ? type.child("dLbls") : sers.get(i).child("dLbls");
            if (d == null || on(val(d, "delete"))) {
                continue;
            }
            if (labelPos == null) {
                labelPos = val(d, "dLblPos");
            }
            showCategory |= on(val(d, "showCatName"));
        }
        PptxNode valAx = axisOf(plot, type, "valAx");
        if (valAx == null) {
            valAx = plot.child("valAx");
        }
        PptxNode catAx = plot.child("catAx");
        if (catAx == null) {
            catAx = plot.child("dateAx");
        }
        Double min = null;
        Double max = null;
        Boolean grid = null;
        String valueTitle = null;
        String categoryTitle = null;
        if (valAx != null) {
            if (catAx == null && plot.all("valAx").size() > 1) {
                // a scatter chart has two value axes: the first is X, the second Y
                catAx = valAx;
                valAx = plot.all("valAx").get(1);
            }
            PptxNode sc = valAx.child("scaling");
            min = sc == null ? null : decimal(val(sc, "min"));
            max = sc == null ? null : decimal(val(sc, "max"));
            grid = valAx.child("majorGridlines") != null ? Boolean.TRUE : Boolean.FALSE;
            valueTitle = axisTitle(valAx);
        }
        ChartElement.AxisStyle primary = valAx == null ? null : axisStyle(valAx, false);
        String[] kinds = null;
        boolean[] secondary = null;
        ChartElement.AxisStyle second = null;
        if (serKinds != null) {
            kinds = new String[n];
            secondary = new boolean[n];
            for (int i = 0; i < n; i++) {
                kinds[i] = serKinds.get(i);
                PptxNode ax = axisOf(plot, serTypes.get(i), "valAx");
                if (ax != null && valAx != null && ax != valAx) { //NOPMD CompareObjectsWithEquals - the same axis node is meant
                    secondary[i] = true;
                    if (second == null) {
                        second = axisStyle(ax, true);
                    }
                }
            }
        }
        int[] gradientEnds = null;
        for (int i = 0; i < n; i++) {
            PptxNode gs = sers.get(i).path("spPr", "gradFill", "gsLst");
            List<PptxNode> stops = gs == null ? null : gs.all("gs");
            long c = stops == null || stops.size() < 2 ? PptxDrawing.NONE
                    : PptxDrawing.color(stops.get(stops.size() - 1), r, PptxDrawing.NONE);
            if (c != PptxDrawing.NONE) {
                if (gradientEnds == null) {
                    gradientEnds = new int[n];
                    for (int j = 0; j < n; j++) {
                        gradientEnds[j] = -1;
                    }
                }
                gradientEnds[i] = PptxDrawing.rgb(c);
            }
        }
        ChartTrends.Trend[][] trends = null;
        ChartTrends.ErrorBars[] errors = null;
        for (int i = 0; i < n; i++) {
            List<PptxNode> tl = sers.get(i).all("trendline");
            if (!tl.isEmpty()) {
                if (trends == null) {
                    trends = new ChartTrends.Trend[n][];
                }
                trends[i] = new ChartTrends.Trend[Math.min(tl.size(), 4)];
                for (int j = 0; j < trends[i].length; j++) {
                    trends[i][j] = trend(tl.get(j));
                }
            }
            for (PptxNode eb : sers.get(i).all("errBars")) {
                String dir = val(eb, "errDir");
                if (dir != null && !"y".equals(dir)) {
                    continue;
                }
                if (errors == null) {
                    errors = new ChartTrends.ErrorBars[n];
                }
                errors[i] = errorBars(eb);
            }
        }
        int[][] seriesPoints = null;
        boolean pie = "pieChart".equals(type.name) || "pie3DChart".equals(type.name)
                || "doughnutChart".equals(type.name);
        for (int i = 0; i < n && !pie; i++) {
            int[] pc = pointColors(sers.get(i), r);
            if (pc != null) {
                if (seriesPoints == null) {
                    seriesPoints = new int[n][];
                }
                seriesPoints[i] = pc;
            }
        }
        if (catAx != null) {
            categoryTitle = axisTitle(catAx);
        }
        int[] pointColors = n > 0 && pie ? pointColors(sers.get(0), r) : null;
        float[] explosion = n > 0 && pie ? explosion(sers.get(0), values0(sers.get(0))) : null;
        double[][] bubbles = null;
        if ("bubbleChart".equals(type.name)) {
            bubbles = new double[n][];
            for (int i = 0; i < n; i++) {
                bubbles[i] = numbers(sers.get(i).child("bubbleSize"));
            }
        }
        if (legendPos < 0 && !showValues && min == null && max == null && grid == null
                && valueTitle == null && categoryTitle == null && pointColors == null
                && bubbles == null && kinds == null && seriesPoints == null
                && labelPos == null && !showCategory && gradientEnds == null
                && trends == null && errors == null && explosion == null
                && (primary == null || primary.format == null && primary.majorUnit == null)) {
            return null;
        }
        return new ChartElement.Style(legendPos, showValues, min, max, categoryTitle,
                valueTitle, grid, pointColors, bubbles, kinds, secondary, primary, second,
                seriesPoints, labelPos, showCategory, gradientEnds, trends, errors,
                explosion);
    }

    private static int values0(PptxNode ser) {
        PptxNode v = ser.child("val");
        return Math.min(MAX_POINTS, numbers(v).length);
    }

    // a pie's c:explosion, in percent of the radius, for the whole series and per c:dPt
    private static float[] explosion(PptxNode ser, int points) {
        double all = Math.max(0, Math.min(400, number(val(ser, "explosion"), 0)));
        float[] out = null;
        if (all > 0) {
            out = new float[points];
            for (int i = 0; i < points; i++) {
                out[i] = (float) (all / 100);
            }
        }
        for (PptxNode d : ser.all("dPt")) {
            String e = val(d, "explosion");
            PptxNode ix = d.child("idx");
            int idx = ix == null ? -1 : (int) ix.num("val", -1);
            if (e == null || idx < 0 || idx >= MAX_POINTS) {
                continue;
            }
            if (out == null || out.length <= idx) {
                float[] grown = new float[Math.max(points, idx + 1)];
                if (out != null) {
                    System.arraycopy(out, 0, grown, 0, out.length);
                }
                out = grown;
            }
            out[idx] = Math.max(0, Math.min(400, number(e, 0))) / 100f;
        }
        return out;
    }

    private static ChartTrends.Trend trend(PptxNode t) {
        String type = val(t, "trendlineType");
        if (!"exp".equals(type) && !"log".equals(type) && !"poly".equals(type)
                && !"power".equals(type) && !"movingAvg".equals(type)) {
            type = "linear";
        }
        PptxNode nm = t.child("name");
        String name = nm == null ? null : nm.allText();
        return new ChartTrends.Trend(type, number(val(t, "order"), 2),
                number(val(t, "period"), 2), name == null || name.length() == 0 ? null : name);
    }

    private static ChartTrends.ErrorBars errorBars(PptxNode eb) {
        String type = val(eb, "errValType");
        if (!"fixedVal".equals(type) && !"percentage".equals(type) && !"stdErr".equals(type)
                && !"cust".equals(type)) {
            type = "stdDev".equals(type) ? type : "fixedVal";
        }
        String dir = val(eb, "errBarType");
        if (!"plus".equals(dir) && !"minus".equals(dir)) {
            dir = "both";
        }
        Double v = decimal(val(eb, "val"));
        double amount = v == null ? ("stdDev".equals(type) ? 1 : 0) : Math.abs(v.doubleValue());
        double[] plus = "cust".equals(type) ? numbers(eb.child("plus")) : null;
        double[] minus = "cust".equals(type) ? numbers(eb.child("minus")) : null;
        return new ChartTrends.ErrorBars(type, dir, amount, plus, minus);
    }

    private static PptxNode axisOf(PptxNode plot, PptxNode type, String axisName) {
        List<PptxNode> ids = type.all("axId");
        for (PptxNode ax : plot.all(axisName)) {
            String id = val(ax, "axId");
            for (PptxNode i : ids) {
                if (id != null && id.equals(i.attr("val"))) {
                    return ax;
                }
            }
        }
        return null;
    }

    // a value axis' number format and major unit, and, for a secondary one, its scale and title
    private static ChartElement.AxisStyle axisStyle(PptxNode ax, boolean full) {
        PptxNode nf = ax.child("numFmt");
        String fmt = nf == null || on(nf.attr("sourceLinked")) ? null : nf.attr("formatCode");
        Double unit = decimal(val(ax, "majorUnit"));
        if (unit != null && !(unit.doubleValue() > 0)) { //NOPMD LogicInversion - NaN is rejected too
            unit = null;
        }
        PptxNode sc = ax.child("scaling");
        return new ChartElement.AxisStyle(full && sc != null ? decimal(val(sc, "min")) : null,
                full && sc != null ? decimal(val(sc, "max")) : null, unit, fmt,
                full ? axisTitle(ax) : null);
    }

    // a series' per-point fill colors from its c:dPt entries, -1 where a point has none
    private static int[] pointColors(PptxNode ser, PptxReader r) {
        int[] pointColors = null;
        for (PptxNode d : ser.all("dPt")) {
            long c = PptxDrawing.color(d.path("spPr", "solidFill"), r, PptxDrawing.NONE);
            PptxNode ix = d.child("idx");
            int idx = ix == null ? -1 : (int) ix.num("val", -1);
            if (idx < 0 || idx >= MAX_POINTS || c == PptxDrawing.NONE) {
                continue;
            }
            if (pointColors == null || pointColors.length <= idx) {
                int[] grown = new int[idx + 1];
                for (int j = 0; j < grown.length; j++) {
                    grown[j] = pointColors != null && j < pointColors.length
                            ? pointColors[j] : -1;
                }
                pointColors = grown;
            }
            pointColors[idx] = PptxDrawing.rgb(c);
        }
        return pointColors;
    }

    // true when a dLbls asks for values to show and is not deleted
    private static boolean shows(PptxNode dLbls) {
        if (dLbls == null || on(val(dLbls, "delete"))) {
            return false;
        }
        return on(val(dLbls, "showVal")) || on(val(dLbls, "showPercent"));
    }

    private static boolean on(String v) {
        return "1".equals(v) || "true".equals(v);
    }

    private static Double decimal(String s) {
        if (s == null) {
            return null;
        }
        try {
            double d = Double.parseDouble(s.trim());
            return Double.isNaN(d) || Double.isInfinite(d) ? null : Double.valueOf(d);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String axisTitle(PptxNode ax) {
        if (on(val(ax, "delete"))) {
            return null;
        }
        PptxNode t = ax.child("title");
        if (t == null) {
            return null;
        }
        String s = t.allText();
        return s.length() == 0 ? null : s;
    }

    /// The view of a 3D chart: `c:view3D` under the chart, and the gap depth and bar shape
    /// under the plot. A value that is missing takes Office's default.
    static View3D view3D(PptxNode v, PptxNode type) {
        View3D d = new View3D();
        String rAng = val(v, "rAngAx");
        PptxNode shape = type.child("shape");
        return new View3D(number(val(v, "rotX"), d.rotX), number(val(v, "rotY"), d.rotY),
                number(val(v, "depthPercent"), d.depthPercent),
                rAng == null ? d.rightAngleAxes : "1".equals(rAng) || "true".equals(rAng),
                number(val(v, "perspective"), d.perspective),
                number(val(type, "gapDepth"), d.gapDepth),
                shape == null ? null : shape.attr("val"));
    }

    private static String val(PptxNode parent, String child) {
        PptxNode c = parent == null ? null : parent.child(child);
        return c == null ? null : c.attr("val");
    }

    // the leading integer of a value such as "15" or "100%"; the fallback when there is none
    private static int number(String s, int fallback) {
        if (s == null) {
            return fallback;
        }
        int i = 0;
        boolean neg = false;
        if (s.length() > 0 && s.charAt(0) == '-') {
            neg = true;
            i = 1;
        }
        long v = 0;
        int start = i;
        while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9' && v < 100000) {
            v = v * 10 + (s.charAt(i) - '0');
            i++;
        }
        if (i == start) {
            return fallback;
        }
        return (int) (neg ? -v : v);
    }

    private static PptxNode cache(PptxNode ref) {
        if (ref == null) {
            return null;
        }
        String[] kinds = {"numRef", "strRef", "multiLvlStrRef"};
        for (String item : kinds) {
            PptxNode c = ref.child(item);
            if (c != null) {
                PptxNode cc = c.child("numCache");
                if (cc == null) {
                    cc = c.child("strCache");
                }
                if (cc == null) {
                    cc = c.child("multiLvlStrCache");
                }
                return cc;
            }
        }
        PptxNode lit = ref.child("numLit");
        return lit != null ? lit : ref.child("strLit");
    }

    private static int count(PptxNode cache) {
        PptxNode pc = cache.child("ptCount");
        int n = pc == null ? -1 : (int) Math.max(-1, Math.min(MAX_POINTS, pc.num("val", -1)));
        if (n < 0) {
            n = 0;
            List<PptxNode> pts = cache.all("pt");
            for (PptxNode item : pts) {
                n = (int) Math.max(n, Math.min(MAX_POINTS, item.num("idx", 0) + 1));
            }
        }
        return n;
    }

    private static double[] numbers(PptxNode ref) {
        PptxNode cache = cache(ref);
        if (cache == null) {
            return new double[0];
        }
        double[] out = new double[count(cache)];
        List<PptxNode> pts = cache.all("pt");
        for (PptxNode p : pts) {
            int idx = (int) p.num("idx", -1);
            if (idx >= 0 && idx < out.length) {
                PptxNode v = p.child("v");
                out[idx] = v == null ? 0 : PptxNode.number(v.text(), 0);
            }
        }
        return out;
    }

    private static String[] strings(PptxNode ref, PptxReader r) {
        PptxNode cache = cache(ref);
        if (cache == null) {
            return new String[0];
        }
        if ("multiLvlStrCache".equals(cache.name)) {
            r.warn("Multi-level chart categories were read as their first level");
            PptxNode lvl = cache.child("lvl");
            if (lvl == null) {
                return new String[0];
            }
            String[] out = new String[count(cache)];
            fill(lvl, out);
            return out;
        }
        String[] out = new String[count(cache)];
        fill(cache, out);
        return out;
    }

    private static void fill(PptxNode holder, String[] out) {
        for (int i = 0; i < out.length; i++) {
            out[i] = "";
        }
        List<PptxNode> pts = holder.all("pt");
        for (PptxNode p : pts) {
            int idx = (int) p.num("idx", -1);
            if (idx >= 0 && idx < out.length) {
                PptxNode v = p.child("v");
                out[idx] = v == null ? "" : v.text();
            }
        }
    }

    /// A table from an `a:tbl`, or null.
    static Table table(PptxNode tbl, PptxReader r, PptxReader.Part part,
            PptxDrawing.Cascade cascade) {
        List<Float> widths = new ArrayList<Float>();
        PptxNode grid = tbl.child("tblGrid");
        if (grid != null) {
            List<PptxNode> cols = grid.all("gridCol");
            for (int i = 0; i < cols.size() && i < MAX_COLUMNS; i++) {
                widths.add(Float.valueOf(Math.max(1, Math.min(10000,
                        PptxDrawing.pt(cols.get(i).num("w", 914400))))));
            }
        }
        List<PptxNode> trs = tbl.all("tr");
        if (trs.size() > MAX_ROWS) {
            r.warn("Rows past " + MAX_ROWS + " of a table were left out");
        }
        int rows = Math.min(MAX_ROWS, trs.size());
        int cols = widths.size();
        for (int i = 0; i < rows; i++) {
            cols = Math.max(cols, Math.min(MAX_COLUMNS, trs.get(i).all("tc").size()));
        }
        if (rows == 0 || cols == 0) {
            r.warn("An empty table was left out");
            return null;
        }
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        boolean[][] taken = new boolean[rows][cols];
        for (int i = 0; i < rows; i++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            List<PptxNode> tcs = trs.get(i).all("tc");
            for (int c = 0; c < cols; c++) {
                if (c >= tcs.size()) {
                    row.add(new ArrayList<Block>());
                    continue;
                }
                PptxNode tc = tcs.get(c);
                row.add(PptxDrawing.blocks(tc.child("txBody"), cascade, r, part));
                if (tc.flag("hMerge", false) || tc.flag("vMerge", false)) {
                    continue;
                }
                int span = (int) Math.max(1, Math.min(cols - c, tc.num("gridSpan", 1)));
                int down = (int) Math.max(1, Math.min(rows - i, tc.num("rowSpan", 1)));
                if (span > 1 || down > 1) {
                    boolean free = true;
                    for (int a = i; a < i + down && free; a++) {
                        for (int b = c; b < c + span; b++) {
                            if (taken[a][b]) {
                                free = false;
                                break;
                            }
                        }
                    }
                    if (free) {
                        for (int a = i; a < i + down; a++) {
                            for (int b = c; b < c + span; b++) {
                                taken[a][b] = true;
                            }
                        }
                        merges.add(new Table.Merge(i, c, down, span));
                    } else {
                        r.warn("Overlapping merged table cells were split");
                    }
                }
            }
            cells.add(row);
        }
        PptxNode pr = tbl.child("tblPr");
        int header = pr != null && pr.flag("firstRow", false) ? 1 : 0;
        Table t = new Table(r.nextId('b'), cells, merges, header);
        if (widths.size() == cols) {
            float[] w = new float[cols];
            for (int i = 0; i < cols; i++) {
                w[i] = widths.get(i).floatValue();
            }
            t = t.withColumnWidths(w);
        }
        return t;
    }
}
