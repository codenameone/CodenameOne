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

import com.codename1.impl.xml.XmlScanner;

import com.codename1.impl.xml.XmlOut;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The pieces of a DrawingML `c:chartSpace` every office format writes alike: a series' data
/// labels and its trendline. The XLSX, PPTX and DOCX writers take them from here so a
/// chart's options are spelled the same way in every file, and the XLSX and PPTX readers
/// share one reading of a chart part: `read` here, over the same element tree.
public final class ChartXml {
    private ChartXml() {
    }

    /// A `c:dLbls` that prints each value and nothing else.
    ///
    /// #### Returns
    ///
    /// the element
    public static String dataLabels() {
        return "<c:dLbls><c:showLegendKey val=\"0\"/><c:showVal val=\"1\"/>"
                + "<c:showCatName val=\"0\"/><c:showSerName val=\"0\"/>"
                + "<c:showPercent val=\"0\"/><c:showBubbleSize val=\"0\"/></c:dLbls>";
    }

    /// The `c:trendlineType` of one of `ChartSpec`'s `TREND_*` constants.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the trendline kind
    ///
    /// #### Returns
    ///
    /// `linear`, `exp` or `movingAvg`, or null for `TREND_NONE`
    public static String trendType(int kind) {
        switch (kind) {
            case ChartSpec.TREND_LINEAR:
                return "linear";
            case ChartSpec.TREND_EXPONENTIAL:
                return "exp";
            case ChartSpec.TREND_MOVING_AVERAGE:
                return "movingAvg";
            default:
                return null;
        }
    }

    /// A `c:trendline`.
    ///
    /// #### Parameters
    ///
    /// - `type`: the `c:trendlineType`, such as `linear` or `movingAvg`
    ///
    /// - `period`: the moving average period, written only for `movingAvg`
    ///
    /// #### Returns
    ///
    /// the element
    public static String trendline(String type, int period) {
        StringBuilder b = new StringBuilder("<c:trendline><c:trendlineType val=\"")
                .append(type).append("\"/>");
        if ("movingAvg".equals(type)) {
            b.append("<c:period val=\"").append(Math.max(2, period)).append("\"/>");
        }
        return b.append("<c:dispRSqr val=\"0\"/><c:dispEq val=\"0\"/></c:trendline>").toString();
    }

    private static final String[] KINDS = {"barChart", "bar3DChart", "lineChart",
        "line3DChart", "areaChart", "area3DChart", "pieChart", "pie3DChart", "ofPieChart",
        "doughnutChart", "scatterChart", "bubbleChart", "radarChart"};

    /// The plot of a chart part as both readers see it: the first plot of a kind there is a
    /// `ChartElement` kind for, its grouping, and every series with the kind of the plot it
    /// sits in, a bar, line or area plot after the first making it a combo chart.
    static final class Plot {
        final PptxNode chart;
        final PptxNode area;
        PptxNode type;
        String typeName = "";
        String kind;
        boolean stacked;
        boolean percent;
        boolean combo;
        // a later plot names value axes other than the first plot's: a secondary axis
        boolean secondary;
        final List<PptxNode> series = new ArrayList<PptxNode>();
        final List<String> seriesKinds = new ArrayList<String>();
        final List<PptxNode> seriesTypes = new ArrayList<PptxNode>();

        Plot(PptxNode chart, PptxNode area) {
            this.chart = chart;
            this.area = area;
        }
    }

    /// The plot of a chart part's root, null when it has no plot of a kind that converts.
    static Plot plot(PptxNode space) {
        PptxNode chart = space == null ? null : space.child("chart");
        PptxNode area = chart == null ? null : chart.child("plotArea");
        if (area == null) {
            return null;
        }
        Plot p = new Plot(chart, area);
        for (int i = 0; i < area.children.size() && p.type == null; i++) {
            PptxNode c = area.children.get(i);
            for (String item : KINDS) {
                if (item.equals(c.name)) {
                    p.type = c;
                    p.typeName = c.name;
                    break;
                }
            }
        }
        if (p.type == null) {
            return p;
        }
        String t = p.typeName;
        if (t.startsWith("bar")) {
            p.kind = horizontal(p.type) ? ChartElement.BAR : ChartElement.COLUMN;
        } else if (t.startsWith("line")) {
            p.kind = ChartElement.LINE;
        } else if (t.startsWith("area")) {
            p.kind = ChartElement.AREA;
        } else if (t.startsWith("doughnut")) {
            p.kind = ChartElement.DOUGHNUT;
        } else if (t.startsWith("scatter") || t.startsWith("bubble")) {
            p.kind = ChartElement.SCATTER;
        } else if (t.startsWith("radar")) {
            p.kind = ChartElement.RADAR;
        } else {
            p.kind = ChartElement.PIE;
        }
        PptxNode grouping = p.type.child("grouping");
        if (grouping != null) {
            String g = grouping.attr("val");
            p.stacked = "stacked".equals(g) || "percentStacked".equals(g);
            p.percent = "percentStacked".equals(g);
        }
        for (PptxNode s : p.type.all("ser")) {
            p.series.add(s);
            p.seriesKinds.add(null);
            p.seriesTypes.add(p.type);
        }
        if (comboable(t)) {
            for (int i = 0; i < area.children.size(); i++) {
                PptxNode c = area.children.get(i);
                if (c == p.type || !comboable(c.name)) { //NOPMD CompareObjectsWithEquals - the same node is meant
                    continue;
                }
                String k = c.name.startsWith("line") ? ChartElement.LINE
                        : c.name.startsWith("area") ? ChartElement.AREA
                        : horizontal(c) ? ChartElement.BAR : ChartElement.COLUMN;
                PptxNode a = c.child("axId");
                PptxNode a0 = p.type.child("axId");
                if (a != null && a0 != null && a.attr("val") != null
                        && !a.attr("val").equals(a0.attr("val"))) {
                    p.secondary = true;
                }
                for (PptxNode s : c.all("ser")) {
                    p.series.add(s);
                    p.seriesKinds.add(k);
                    p.seriesTypes.add(c);
                    p.combo = true;
                }
            }
        }
        return p;
    }

    private static boolean horizontal(PptxNode barPlot) {
        PptxNode dir = barPlot.child("barDir");
        return dir != null && "bar".equals(dir.attr("val"));
    }

    private static boolean comboable(String typeName) {
        return "barChart".equals(typeName) || "lineChart".equals(typeName)
                || "areaChart".equals(typeName);
    }

    /// Reads a chart part, the shared reading the XLSX reader maps onto its own model.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the part, a `c:chartSpace`
    ///
    /// #### Returns
    ///
    /// the chart, null when the part is not well formed enough to have a root
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the part cannot be read
    public static Space read(byte[] xml) throws IOException {
        PptxNode root = PptxNode.parse(xml, new long[] {XmlScanner.MAX_DOCUMENT},
                new ArrayList<String>());
        if (root == null) {
            return null;
        }
        Space out = new Space();
        out.plot = plot(root);
        PptxNode area = out.plot == null ? null : out.plot.area;
        if (area != null) {
            for (int i = 0; i < area.children.size(); i++) {
                String n = area.children.get(i).name;
                if (n.endsWith("Chart")) {
                    out.plots.add(n);
                }
            }
        }
        StringBuilder title = new StringBuilder();
        out.walk(root, false, false, title, 0);
        out.title = title.length() == 0 ? null : title.toString();
        return out;
    }

    /// A chart part as `read` found it: the plots in order, the first one's grouping, the
    /// title, legend, value labels, trendline, the cell ranges its series name and the
    /// extensions it carries.
    public static final class Space {
        Plot plot;
        final List<String> plots = new ArrayList<String>();
        String title;
        boolean legend;
        boolean values;
        String trendType;
        int trendPeriod;
        boolean binned;
        final List<String> extensions = new ArrayList<String>();
        final List<String> nameFormulas = new ArrayList<String>();
        final List<String> dataFormulas = new ArrayList<String>();

        Space() {
        }

        private void walk(PptxNode n, boolean inTitle, boolean inName, StringBuilder title,
                int depth) {
            if (depth > PptxNode.MAX_DEPTH) {
                return;
            }
            String tag = n.name;
            if (inTitle) {
                if ("strRef".equals(tag)) {
                    // a title's own references name no data
                    return;
                }
                if ("t".equals(tag)) {
                    title.append(n.text());
                }
            } else if ("extLst".equals(tag)) {
                if (!inName) {
                    extensionsOf(n, depth);
                }
                return;
            } else if ("legend".equals(tag)) {
                legend = true;
            } else if ("showVal".equals(tag)) {
                String v = n.attr("val");
                values |= v == null || "1".equals(v) || "true".equals(v);
            } else if ("trendlineType".equals(tag)) {
                String t = n.attr("val");
                if ("linear".equals(t) || "exp".equals(t) || "movingAvg".equals(t)) {
                    trendType = t;
                }
            } else if ("period".equals(tag)) {
                int p = (int) n.num("val", -1);
                if (p >= 2 && p <= 255) {
                    trendPeriod = p;
                }
            } else if ("binning".equals(tag)) {
                binned = true;
            } else if ("f".equals(tag)) {
                (inName ? nameFormulas : dataFormulas).add(n.text());
            }
            boolean t = inTitle || "title".equals(tag);
            boolean nm = inName || !t && "tx".equals(tag);
            for (int i = 0; i < n.children.size(); i++) {
                walk(n.children.get(i), t, nm, title, depth + 1);
            }
        }

        private void extensionsOf(PptxNode n, int depth) {
            if (depth > PptxNode.MAX_DEPTH) {
                return;
            }
            if ("ext".equals(n.name) && n.attr("uri") != null) {
                extensions.add(n.attr("uri"));
            }
            for (int i = 0; i < n.children.size(); i++) {
                extensionsOf(n.children.get(i), depth + 1);
            }
        }

        /// The element name of each plot in the plot area, in order, such as `barChart`.
        ///
        /// #### Returns
        ///
        /// the names, a copy
        public List<String> getPlots() {
            return new ArrayList<String>(plots);
        }

        /// Whether the first plot is a bar plot whose bars run sideways.
        ///
        /// #### Returns
        ///
        /// true for a `c:barDir` of `bar`
        public boolean isHorizontal() {
            PptxNode area = plot == null ? null : plot.area;
            PptxNode first = null;
            for (int i = 0; area != null && i < area.children.size() && first == null; i++) {
                if (area.children.get(i).name.endsWith("Chart")) {
                    first = area.children.get(i);
                }
            }
            return first != null && horizontal(first);
        }

        /// The `c:grouping` of the first plot.
        ///
        /// #### Returns
        ///
        /// `standard`, `stacked`, `percentStacked`, or null when it has none
        public String getGrouping() {
            PptxNode area = plot == null ? null : plot.area;
            for (int i = 0; area != null && i < area.children.size(); i++) {
                PptxNode c = area.children.get(i);
                if (c.name.endsWith("Chart")) {
                    PptxNode g = c.child("grouping");
                    return g == null ? null : g.attr("val");
                }
            }
            return null;
        }

        /// The title's text, null when it has none.
        ///
        /// #### Returns
        ///
        /// the title
        public String getTitle() {
            return title;
        }

        /// Whether the chart has a `c:legend`.
        ///
        /// #### Returns
        ///
        /// true when it shows a legend
        public boolean isLegend() {
            return legend;
        }

        /// Whether any data labels print values.
        ///
        /// #### Returns
        ///
        /// true when a `c:showVal` is on
        public boolean isValues() {
            return values;
        }

        /// The last `c:trendlineType` of a kind the model has.
        ///
        /// #### Returns
        ///
        /// `linear`, `exp` or `movingAvg`, null for none
        public String getTrendType() {
            return trendType;
        }

        /// The moving average period.
        ///
        /// #### Returns
        ///
        /// the period, 0 when the part gives none
        public int getTrendPeriod() {
            return trendPeriod;
        }

        /// Whether an extension list outside a title or a series name carries this `uri`.
        ///
        /// #### Parameters
        ///
        /// - `uri`: the extension's uri
        ///
        /// #### Returns
        ///
        /// true when it does
        public boolean hasExtension(String uri) {
            return extensions.contains(uri);
        }

        /// The formulas inside series names, which may be literals or defined names.
        ///
        /// #### Returns
        ///
        /// the formulas, a copy
        public List<String> getNameFormulas() {
            return new ArrayList<String>(nameFormulas);
        }

        /// Every other formula outside the title: the data the series take.
        ///
        /// #### Returns
        ///
        /// the formulas, a copy
        public List<String> getDataFormulas() {
            return new ArrayList<String>(dataFormulas);
        }

        /// Whether a chartex (`cx:chartSpace`) series bins its values: a histogram.
        ///
        /// #### Returns
        ///
        /// true for a `cx:binning`
        public boolean isBinned() {
            return binned;
        }

        /// The `ChartElement` kind of the first plot that converts, such as
        /// `ChartElement.COLUMN`.
        ///
        /// #### Returns
        ///
        /// the kind, null when no plot converts
        public String getKind() {
            return plot == null ? null : plot.kind;
        }

        /// Whether series of another bar, line or area plot share the first plot.
        ///
        /// #### Returns
        ///
        /// true for a combo chart
        public boolean isCombo() {
            return plot != null && plot.combo;
        }

        /// Whether a later plot of a combo chart sits on value axes of its own.
        ///
        /// #### Returns
        ///
        /// true for a secondary axis
        public boolean isSecondary() {
            return plot != null && plot.secondary;
        }
    }

    /// A whole `c:chartSpace` part for a chart, as PowerPoint and Excel write it and the one
    /// writer every editor shares: what a Word document's `word/charts/chartN.xml` holds.
    ///
    /// #### Parameters
    ///
    /// - `spec`: the chart
    ///
    /// - `width`: the chart's width in points
    ///
    /// - `height`: the chart's height in points
    ///
    /// #### Returns
    ///
    /// the part, UTF-8
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the part cannot be written
    public static byte[] write(ChartSpec spec, float width, float height) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        PptxChart.write(x, spec.toElement("chart", 0, 0, width, height));
        x.flush();
        return b.toByteArray();
    }

    /// A chart part read back into the options and data a chart is built from: the inverse
    /// of `write`, and what any `c:chartSpace` an office suite wrote converts to.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the part
    ///
    /// #### Returns
    ///
    /// the chart, null when the part has no plot that converts
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the part cannot be read
    public static ChartSpec readSpec(byte[] xml) throws IOException {
        PptxNode root = PptxNode.parse(xml, new long[] {XmlScanner.MAX_DOCUMENT},
                new ArrayList<String>());
        if (root == null) {
            return null;
        }
        ChartElement e = PptxChartReader.chart(root, "chart", null, 0, 0, 1, 1,
                PptxReader.detached());
        Space s = read(xml);
        if (e == null || s == null) {
            return null;
        }
        int n = e.seriesCount();
        int cats = e.categoryCount();
        String[] names = new String[n];
        String[] labels = new String[cats];
        double[][] values = new double[n][];
        for (int i = 0; i < n; i++) {
            names[i] = e.seriesName(i);
            values[i] = e.values(i);
        }
        for (int i = 0; i < cats; i++) {
            labels[i] = e.category(i);
        }
        String g = s.getGrouping();
        int grouping = "percentStacked".equals(g) ? ChartSpec.PERCENT_STACKED
                : "stacked".equals(g) ? ChartSpec.STACKED : ChartSpec.STANDARD;
        String t = s.getTrendType();
        int trend = "linear".equals(t) ? ChartSpec.TREND_LINEAR : "exp".equals(t)
                ? ChartSpec.TREND_EXPONENTIAL : "movingAvg".equals(t) ? ChartSpec.TREND_MOVING_AVERAGE
                : ChartSpec.TREND_NONE;
        return new ChartSpec(s.isCombo() ? ChartSpec.COMBO : e.kind).setData(labels, names, values)
                .setTitle(s.getTitle()).setLegend(s.isLegend()).setDataLabels(s.isValues())
                .setGrouping(grouping).setTrendline(trend, s.getTrendPeriod())
                .setSecondaryAxis(s.isCombo() && s.isSecondary());
    }
}
