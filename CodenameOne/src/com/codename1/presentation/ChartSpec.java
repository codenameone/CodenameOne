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

import com.codename1.ui.chart.Chart;

/// The one chart vocabulary every office editor speaks: the data and the options of a chart,
/// built into a `com.codename1.ui.chart.Chart` through `ChartElement#toChart`, so a
/// spreadsheet, a slide and a document draw the same chart from the same data and options.
///
/// A spec is a mutable builder; `toElement` and `toChart` read it as it stands.
///
/// ```java
/// Chart c = new ChartSpec(ChartElement.COLUMN)
///         .setData(new String[] {"Q1", "Q2"}, new String[] {"Sales"},
///                 new double[][] {{3, 5}})
///         .setGrouping(ChartSpec.STACKED)
///         .setTrendline(ChartSpec.TREND_LINEAR, 2)
///         .setDataLabels(true)
///         .toChart();
/// ```
public final class ChartSpec {
    /// Series side by side.
    public static final int STANDARD = 0;
    /// Series stacked on one another.
    public static final int STACKED = 1;
    /// Series stacked as shares of each category's total.
    public static final int PERCENT_STACKED = 2;

    /// No trendline.
    public static final int TREND_NONE = 0;
    /// A least squares line.
    public static final int TREND_LINEAR = 1;
    /// An exponential fit.
    public static final int TREND_EXPONENTIAL = 2;
    /// A moving average over `getTrendPeriod` points.
    public static final int TREND_MOVING_AVERAGE = 3;

    /// The kind of a combo chart: the first series as columns, the rest as lines.
    public static final String COMBO = "combo";

    // the colors every editor draws series with, Office's accents
    private static final int[] PALETTE = {0x4472C4, 0xED7D31, 0xA5A5A5, 0xFFC000, 0x5B9BD5,
        0x70AD47};

    private String kind;
    private int grouping;
    private boolean secondaryAxis;
    private int trendline;
    private int trendPeriod = 2;
    private boolean dataLabels;
    private String title;
    private boolean legend = true;
    private String categoryTitle;
    private String valueTitle;
    private int[] colors;
    private String[] categories = new String[0];
    private String[] seriesNames = new String[0];
    private double[][] values = new double[0][];
    private double[][] bubbleSizes;

    /// A spec of the given kind: one of `ChartElement`'s kind constants or `COMBO`.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind
    public ChartSpec(String kind) {
        this.kind = kind == null ? ChartElement.COLUMN : kind;
    }

    /// The kind, one of `ChartElement`'s kind constants or `COMBO`.
    public String getKind() {
        return kind;
    }

    /// Sets the kind.
    public ChartSpec setKind(String value) {
        kind = value == null ? ChartElement.COLUMN : value;
        return this;
    }

    /// `STANDARD`, `STACKED` or `PERCENT_STACKED`.
    public int getGrouping() {
        return grouping;
    }

    /// Whether a combo chart plots its line series against a secondary value axis.
    ///
    /// #### Returns
    ///
    /// true when the lines have their own axis on the right
    public boolean isSecondaryAxis() {
        return secondaryAxis;
    }

    /// Puts a combo chart's line series on a secondary value axis; ignored by other kinds.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a secondary axis
    ///
    /// #### Returns
    ///
    /// this spec
    public ChartSpec setSecondaryAxis(boolean value) {
        secondaryAxis = value;
        return this;
    }

    /// Sets the grouping; ignored by kinds that cannot stack.
    public ChartSpec setGrouping(int value) {
        grouping = value < STANDARD || value > PERCENT_STACKED ? STANDARD : value;
        return this;
    }

    /// One of the `TREND_*` constants.
    public int getTrendline() {
        return trendline;
    }

    /// The moving average period.
    public int getTrendPeriod() {
        return trendPeriod;
    }

    /// Sets the trendline drawn for every series.
    ///
    /// #### Parameters
    ///
    /// - `kind`: one of the `TREND_*` constants
    ///
    /// - `period`: the moving average period, 2 or more
    public ChartSpec setTrendline(int kind, int period) {
        trendline = kind < TREND_NONE || kind > TREND_MOVING_AVERAGE ? TREND_NONE : kind;
        trendPeriod = Math.max(2, period);
        return this;
    }

    /// Whether each value is printed on the chart.
    public boolean isDataLabels() {
        return dataLabels;
    }

    /// Shows or hides the values.
    public ChartSpec setDataLabels(boolean value) {
        dataLabels = value;
        return this;
    }

    /// The title, or null.
    public String getTitle() {
        return title;
    }

    /// Sets the title; null or empty for none.
    public ChartSpec setTitle(String value) {
        title = value;
        return this;
    }

    /// Whether a legend shows.
    public boolean isLegend() {
        return legend;
    }

    /// Shows or hides the legend.
    public ChartSpec setLegend(boolean value) {
        legend = value;
        return this;
    }

    /// Sets the category and value axis titles; null for none.
    public ChartSpec setAxisTitles(String category, String value) {
        categoryTitle = category;
        valueTitle = value;
        return this;
    }

    /// The 0xRRGGBB every editor draws series `i` with when no colors are set: Office's
    /// accents, in turn.
    ///
    /// #### Parameters
    ///
    /// - `i`: the series
    ///
    /// #### Returns
    ///
    /// the color
    public static int paletteColor(int i) {
        return PALETTE[Math.abs(i) % PALETTE.length];
    }

    /// Sets one 0xRRGGBB per series, or null for `paletteColor`'s.
    public ChartSpec setColors(int[] value) {
        colors = value == null ? null : copy(value);
        return this;
    }

    /// Sets the data.
    ///
    /// #### Parameters
    ///
    /// - `cats`: the category labels; for a scatter or bubble chart, the x values as text
    ///
    /// - `names`: one name per series
    ///
    /// - `data`: one row per series, one value per category; a histogram's samples
    public ChartSpec setData(String[] cats, String[] names, double[][] data) {
        categories = cats == null ? new String[0] : cats;
        seriesNames = names == null ? new String[0] : names;
        values = data == null ? new double[0][] : data;
        return this;
    }

    /// Sets one row of bubble sizes per series of a bubble chart.
    public ChartSpec setBubbleSizes(double[][] value) {
        bubbleSizes = value;
        return this;
    }

    /// The categories.
    public String[] getCategories() {
        return categories;
    }

    /// The series names.
    public String[] getSeriesNames() {
        return seriesNames;
    }

    /// The values, one row per series.
    public double[][] getValues() {
        return values;
    }

    /// This spec as a slide chart of the given bounds, carrying every option.
    ///
    /// #### Parameters
    ///
    /// - `id`: the element id
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `w`: width
    ///
    /// - `h`: height
    public ChartElement toElement(String id, float x, float y, float w, float h) {
        boolean combo = COMBO.equals(kind);
        String k = combo ? ChartElement.COLUMN : kind;
        boolean stacks = ChartElement.COLUMN.equals(k) || ChartElement.BAR.equals(k)
                || ChartElement.LINE.equals(k) || ChartElement.AREA.equals(k);
        boolean stacked = stacks && !combo && grouping != STANDARD;
        int n = values.length;
        int[] cols = colors;
        if (cols == null) {
            cols = new int[Math.max(n, ChartElement.PIE.equals(k) || ChartElement.DOUGHNUT.equals(k)
                    ? PALETTE.length : 0)];
            for (int i = 0; i < cols.length; i++) {
                cols[i] = PALETTE[i % PALETTE.length];
            }
        }
        ChartElement e = new ChartElement(id, null, k, x, y, w, h, 0, title, stacked, legend,
                categories, seriesNames, values, cols, null,
                stacked && grouping == PERCENT_STACKED);
        String[] kinds = null;
        boolean[] second = null;
        if (combo && n > 1) {
            kinds = new String[n];
            kinds[0] = ChartElement.COLUMN;
            second = secondaryAxis ? new boolean[n] : null;
            for (int i = 1; i < n; i++) {
                kinds[i] = ChartElement.LINE;
                if (second != null) {
                    second[i] = true;
                }
            }
        }
        ChartTrends.Trend[][] trends = null;
        boolean xy = ChartElement.SCATTER.equals(k) || ChartElement.BUBBLE.equals(k);
        // Office draws no trendline on a stacked series, and refuses a file that gives one
        if (trendline != TREND_NONE && (grouping == STANDARD || xy) && !ChartElement.PIE.equals(k)
                && !ChartElement.DOUGHNUT.equals(k) && !ChartElement.RADAR.equals(k)
                && !ChartElement.HISTOGRAM.equals(k)) {
            String t = trendline == TREND_LINEAR ? "linear"
                    : trendline == TREND_EXPONENTIAL ? "exp" : "movingAvg";
            trends = new ChartTrends.Trend[n][];
            for (int i = 0; i < n; i++) {
                trends[i] = new ChartTrends.Trend[] {new ChartTrends.Trend(t, 2, trendPeriod, null)};
            }
        }
        ChartElement.Style s = new ChartElement.Style(-1, dataLabels, null, null, categoryTitle,
                valueTitle, null, null, ChartElement.BUBBLE.equals(k) ? bubbleSizes : null, kinds,
                second, null, null, null, null, false, null, trends, null, null);
        return e.withStyle(s);
    }

    /// This spec drawn: the one renderer every editor uses.
    ///
    /// #### Returns
    ///
    /// a chart component, not yet animated in
    public Chart toChart() {
        Chart c = toElement("chart", 0, 0, 100, 100).toChart();
        c.setAnimationDuration(0);
        return c;
    }

    private static int[] copy(int[] a) {
        int[] c = new int[a.length];
        System.arraycopy(a, 0, c, 0, a.length);
        return c;
    }

    /// This chart drawn as an image by the shared renderer, at the pixel density slides and
    /// exports use: what a document's PDF export places, so a chart prints as it shows.
    ///
    /// #### Parameters
    ///
    /// - `widthPoints`: the width in points
    ///
    /// - `heightPoints`: the height in points
    ///
    /// #### Returns
    ///
    /// the image
    public com.codename1.ui.Image toImage(float widthPoints, float heightPoints) {
        return SlideRenderer.chartImage(toElement("chart", 0, 0, widthPoints, heightPoints),
                widthPoints, heightPoints);
    }

    /// Draws the chart onto a PDF page as vectors -- the layout [#toImage(float, float)]
    /// draws, with its text as text and its lines as paths.
    ///
    /// #### Parameters
    ///
    /// - `canvas`: the page canvas
    ///
    /// - `x`: left, points
    ///
    /// - `y`: top, points
    ///
    /// - `widthPoints`: width, points
    ///
    /// - `heightPoints`: height, points
    public void drawPdf(com.codename1.pdf.PdfCanvas canvas, float x, float y, float widthPoints,
            float heightPoints) {
        drawPdf(canvas, x, y, widthPoints, heightPoints, null);
    }

    /// Draws the chart onto a PDF page as [#drawPdf(com.codename1.pdf.PdfCanvas, float, float, float, float)]
    /// does, setting text the standard fonts cannot encode in the first of `fallbacks` that
    /// covers it.
    ///
    /// #### Parameters
    ///
    /// - `canvas`: the page canvas
    ///
    /// - `x`: left, points
    ///
    /// - `y`: top, points
    ///
    /// - `widthPoints`: width, points
    ///
    /// - `heightPoints`: height, points
    ///
    /// - `fallbacks`: fonts for text in other scripts, typically the document's TrueType
    ///   fonts; null for none
    public void drawPdf(com.codename1.pdf.PdfCanvas canvas, float x, float y, float widthPoints,
            float heightPoints, java.util.List<com.codename1.pdf.PdfFont> fallbacks) {
        SlideRenderer.chartPdf(toElement("chart", 0, 0, widthPoints, heightPoints), canvas, x, y,
                widthPoints, heightPoints, 1, fallbacks);
    }

    /// The options and data of a chart element, so an editor can change one option and build
    /// the element again with `toElement`. Styling `ChartSpec` has no word for (3D views, axis
    /// scales, per-point colors) is not carried.
    ///
    /// #### Parameters
    ///
    /// - `e`: the chart
    ///
    /// #### Returns
    ///
    /// the spec
    public static ChartSpec of(ChartElement e) {
        ChartElement.Style st = e.getStyle();
        boolean combo = st.seriesKinds != null;
        int n = e.seriesCount();
        String[] names = new String[n];
        double[][] v = new double[n][];
        int[] cols = new int[n];
        boolean second = false;
        for (int i = 0; i < n; i++) {
            names[i] = e.seriesName(i);
            cols[i] = e.seriesColor(i);
            v[i] = e.values(i);
            second |= st.secondary != null && i < st.secondary.length && st.secondary[i];
        }
        String[] cats = new String[e.categoryCount()];
        for (int i = 0; i < cats.length; i++) {
            cats[i] = e.category(i);
        }
        int trend = TREND_NONE;
        int period = 0;
        ChartTrends.Trend[] t = st.trends == null || st.trends.length == 0 ? null : st.trends[0];
        if (t != null && t.length > 0 && t[0] != null) {
            trend = "linear".equals(t[0].type) ? TREND_LINEAR : "exp".equals(t[0].type)
                    ? TREND_EXPONENTIAL : "movingAvg".equals(t[0].type) ? TREND_MOVING_AVERAGE : TREND_NONE;
            period = t[0].period;
        }
        return new ChartSpec(combo ? COMBO : e.kind).setData(cats, names, v).setTitle(e.title)
                .setLegend(e.legend).setDataLabels(st.showValues)
                .setGrouping(!e.stacked ? STANDARD : e.percent ? PERCENT_STACKED : STACKED)
                .setTrendline(trend, period).setSecondaryAxis(combo && second)
                .setColors(n == 0 ? null : cols);
    }
    /// The chart `original` with only the options this spec changed from `of(original)`
    /// applied: everything `ChartSpec` has no word for -- the 3D view, axis scales and number
    /// formats, per-point colors, label placement, error bars, the element's name and rotation
    /// -- is kept as the file gave it. An editor changing one option calls this, never
    /// `toElement`, which builds a chart from the spec alone.
    ///
    /// #### Parameters
    ///
    /// - `original`: the chart the spec was read from with `of`
    ///
    /// #### Returns
    ///
    /// the changed chart
    public ChartElement applyTo(ChartElement original) {
        ChartSpec was = of(original);
        ChartElement fresh = toElement(original.id, original.x, original.y, original.width,
                original.height);
        ChartElement.Style os = original.getStyle();
        ChartElement.Style fs = fresh.getStyle();
        boolean kindChanged = !eq(was.kind, kind);
        boolean groupingChanged = was.grouping != grouping;
        boolean trendChanged = was.trendline != trendline || was.trendPeriod != trendPeriod;
        boolean secondChanged = was.secondaryAxis != secondaryAxis;
        boolean dataChanged = !sameData(was);
        String k = kindChanged ? fresh.kind : original.kind;
        boolean stacked = kindChanged || groupingChanged ? fresh.stacked : original.stacked;
        boolean percent = kindChanged || groupingChanged ? fresh.percent : original.percent;
        boolean legendOn = was.legend != legend ? fresh.legend : original.legend;
        String t = eq(was.title, title) ? original.title : fresh.title;
        int[] cols = colors != null && !sameInts(was.colors, colors) ? copy(colors) : null;
        int n = original.seriesCount();
        String[] cats = new String[original.categoryCount()];
        for (int i = 0; i < cats.length; i++) {
            cats[i] = original.category(i);
        }
        String[] names = new String[n];
        double[][] v = new double[n][];
        for (int i = 0; i < n; i++) {
            names[i] = original.seriesName(i);
            v[i] = original.values(i);
        }
        if (dataChanged) {
            cats = categories;
            names = seriesNames;
            v = values;
        }
        ChartElement e = new ChartElement(original.id, original.name, k, original.x, original.y,
                original.width, original.height, original.rotation, t, stacked, legendOn, cats,
                names, v, cols != null ? cols : original.rawColors(), original.view3D, percent);
        boolean combo = kindChanged || secondChanged;
        boolean trends = kindChanged || groupingChanged || trendChanged;
        ChartElement.Style s = new ChartElement.Style(os.legendPosition,
                was.dataLabels != dataLabels ? fs.showValues : os.showValues, os.min, os.max,
                eq(was.categoryTitle, categoryTitle) ? os.categoryTitle : fs.categoryTitle,
                eq(was.valueTitle, valueTitle) ? os.valueTitle : fs.valueTitle, os.grid,
                os.pointColors, dataChanged || kindChanged ? fs.bubbleSizes : os.bubbleSizes,
                combo ? fs.seriesKinds : os.seriesKinds, combo ? fs.secondary : os.secondary,
                os.primaryAxis, os.secondaryAxis, os.seriesPointColors, os.labelPosition,
                os.showCategory, os.gradientEnds, trends ? fs.trends : os.trends,
                os.errorBars, os.explosion);
        return e.withStyle(s);
    }

    private static boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    private static boolean sameInts(int[] a, int[] b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean sameData(ChartSpec o) {
        if (o.categories.length != categories.length || o.values.length != values.length) {
            return false;
        }
        for (int i = 0; i < categories.length; i++) {
            if (!eq(o.categories[i], categories[i])) {
                return false;
            }
        }
        for (int i = 0; i < values.length; i++) {
            if (!eq(o.seriesNames[i], seriesNames[i]) || o.values[i].length != values[i].length) {
                return false;
            }
            for (int j = 0; j < values[i].length; j++) {
                if (Double.doubleToLongBits(o.values[i][j]) != Double.doubleToLongBits(values[i][j])) {
                    return false;
                }
            }
        }
        return true;
    }
}
