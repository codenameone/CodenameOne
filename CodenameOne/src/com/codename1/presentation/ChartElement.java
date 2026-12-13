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
import com.codename1.ui.chart.Chart3DPainter;
import com.codename1.ui.chart.ChartContext;
import com.codename1.ui.chart.View3D;
import com.codename1.ui.chart.axis.Axis;
import com.codename1.ui.chart.axis.CategoryAxis;
import com.codename1.ui.chart.axis.NumberAxis;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.ui.chart.series.ErrorBarSeries;
import com.codename1.ui.chart.series.HistogramSeries;
import com.codename1.ui.chart.series.LineSeries;
import com.codename1.ui.chart.series.PieSeries;
import com.codename1.ui.chart.series.RadarSeries;
import com.codename1.ui.chart.series.ScatterSeries;

/// A chart on a slide: its data -- categories, named series of values, colors -- and its
/// kind. It is drawn by `com.codename1.ui.chart.Chart`, so a slide's chart looks like and
/// animates like any other chart in the application, and `toChart` gives the live,
/// interactive component for a slide show that wants one.
///
/// PPTX charts (`c:chartSpace`) and ODF charts are read into this model; a kind or option the
/// model lacks falls back to the nearest kind.
public final class ChartElement extends SlideElement {
    /// Vertical bars (OOXML's column chart).
    public static final String COLUMN = "column";

    /// Horizontal bars.
    public static final String BAR = "bar";

    /// Lines.
    public static final String LINE = "line";

    /// Filled areas under lines.
    public static final String AREA = "area";

    /// A pie of the first series.
    public static final String PIE = "pie";

    /// A pie with a hole.
    public static final String DOUGHNUT = "doughnut";

    /// Points: the categories, read as numbers, are x and every series is y; see
    /// [#xValues()].
    public static final String SCATTER = "scatter";

    /// A radar (spider) chart.
    public static final String RADAR = "radar";

    /// A histogram: each series' values are samples, counted into equal-width bins.
    public static final String HISTOGRAM = "histogram";

    /// A bubble chart: a scatter whose points are sized by the style's bubble sizes.
    public static final String BUBBLE = "bubble";

    /// The kind, one of the constants.
    public final String kind;

    /// The title, or null.
    public final String title;

    /// True when bars or areas of different series stack.
    public final boolean stacked;

    /// True when a legend is shown.
    public final boolean legend;

    /// How the chart is viewed in three dimensions, or null for a flat chart. Columns, bars,
    /// lines, areas and pies have a 3D form; other kinds are drawn flat whatever it holds.
    public final View3D view3D;

    /// True when stacked series are drawn as shares of each category's total (a 100%
    /// stacked chart); the values stay as they were read.
    public final boolean percent;

    private final String[] categories;
    private final String[] seriesNames;
    private final double[][] values;
    private final int[] colors;

    /// A chart.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `kind`: one of the kind constants
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    ///
    /// - `categories`: the category labels
    ///
    /// - `seriesNames`: one name per series
    ///
    /// - `values`: one row of values per series, one value per category
    public ChartElement(String id, String kind, float x, float y, float width, float height,
            String[] categories, String[] seriesNames, double[][] values) {
        this(id, null, kind, x, y, width, height, 0, null, false, true, categories,
                seriesNames, values, null);
    }

    /// A chart with every property.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `name`: a name, or null
    ///
    /// - `kind`: one of the kind constants
    ///
    /// - `x`: left edge
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    ///
    /// - `rotation`: degrees clockwise
    ///
    /// - `title`: the title, or null
    ///
    /// - `stacked`: whether series stack
    ///
    /// - `legend`: whether a legend shows
    ///
    /// - `categories`: the category labels
    ///
    /// - `seriesNames`: the series names
    ///
    /// - `values`: one row per series
    ///
    /// - `colors`: one 0xRRGGBB per series, or null for the chart theme's
    public ChartElement(String id, String name, String kind, float x, float y, float width,
            float height, float rotation, String title, boolean stacked, boolean legend,
            String[] categories, String[] seriesNames, double[][] values, int[] colors) {
        this(id, name, kind, x, y, width, height, rotation, title, stacked, legend, categories,
                seriesNames, values, colors, null);
    }

    /// A chart from every value, drawn in three dimensions when `view3D` is not null.
    public ChartElement(String id, String name, String kind, float x, float y, float width,
            float height, float rotation, String title, boolean stacked, boolean legend,
            String[] categories, String[] seriesNames, double[][] values, int[] colors,
            View3D view3D) {
        this(id, name, kind, x, y, width, height, rotation, title, stacked, legend, categories,
                seriesNames, values, colors, view3D, false);
    }

    /// A chart from every value; `percent` draws stacked series as shares of each
    /// category's total.
    public ChartElement(String id, String name, String kind, float x, float y, float width,
            float height, float rotation, String title, boolean stacked, boolean legend,
            String[] categories, String[] seriesNames, double[][] values, int[] colors,
            View3D view3D, boolean percent) {
        super(id, name, x, y, width, height, rotation, false, false);
        this.view3D = view3D;
        this.percent = percent && stacked;
        this.kind = kind(kind);
        this.title = title;
        this.stacked = stacked;
        this.legend = legend;
        this.categories = categories == null ? new String[0] : copy(categories);
        int n = values == null ? 0 : values.length;
        this.values = new double[n][];
        for (int i = 0; i < n; i++) {
            double[] row = values[i] == null ? new double[0] : values[i];
            this.values[i] = new double[row.length];
            System.arraycopy(row, 0, this.values[i], 0, row.length);
        }
        this.seriesNames = new String[n];
        for (int i = 0; i < n; i++) {
            this.seriesNames[i] = seriesNames != null && i < seriesNames.length
                    && seriesNames[i] != null ? seriesNames[i] : "Series " + (i + 1);
        }
        if (colors == null) {
            this.colors = null;
        } else {
            this.colors = new int[colors.length];
            System.arraycopy(colors, 0, this.colors, 0, colors.length);
        }
    }

    private static String[] copy(String[] a) {
        String[] c = new String[a.length];
        for (int i = 0; i < a.length; i++) {
            c[i] = a[i] == null ? "" : a[i];
        }
        return c;
    }

    private static String kind(String k) {
        String[] all = {COLUMN, BAR, LINE, AREA, PIE, DOUGHNUT, SCATTER, RADAR, HISTOGRAM,
            BUBBLE};
        for (String s : all) {
            if (s.equals(k)) {
                return s;
            }
        }
        return COLUMN;
    }

    /// The x values of a scatter chart: its categories read as numbers, as PPTX's xVal and
    /// ODF's x range hold them, or 1, 2, 3... where a category is not a number.
    ///
    /// #### Returns
    ///
    /// one x value per category
    public double[] xValues() {
        int n = maxLength();
        double[] xs = new double[n];
        for (int j = 0; j < n; j++) {
            String s = j < categories.length ? categories[j] : null;
            double v = j + 1;
            if (s != null) {
                try {
                    v = Double.parseDouble(s.trim());
                } catch (NumberFormatException e) {
                    v = j + 1;
                }
            }
            xs[j] = Double.isNaN(v) || Double.isInfinite(v) ? j + 1 : v;
        }
        return xs;
    }

    /// The number of categories.
    ///
    /// #### Returns
    ///
    /// the count
    public int categoryCount() {
        return categories.length;
    }

    /// A category label.
    ///
    /// #### Parameters
    ///
    /// - `i`: the index
    ///
    /// #### Returns
    ///
    /// the label
    public String category(int i) {
        return categories[i];
    }

    /// The number of series.
    ///
    /// #### Returns
    ///
    /// the count
    public int seriesCount() {
        return values.length;
    }

    /// A series name.
    ///
    /// #### Parameters
    ///
    /// - `i`: the series
    ///
    /// #### Returns
    ///
    /// the name
    public String seriesName(int i) {
        return seriesNames[i];
    }

    /// A copy of one series' values.
    ///
    /// #### Parameters
    ///
    /// - `i`: the series
    ///
    /// #### Returns
    ///
    /// the values
    public double[] values(int i) {
        double[] c = new double[values[i].length];
        System.arraycopy(values[i], 0, c, 0, c.length);
        return c;
    }

    /// The color of a series, or -1 when the chart theme picks it.
    ///
    /// #### Parameters
    ///
    /// - `i`: the series
    ///
    /// #### Returns
    ///
    /// 0xRRGGBB or -1
    public int seriesColor(int i) {
        return colors != null && i < colors.length && colors[i] >= 0 ? colors[i] & 0xffffff : -1;
    }

    /// This chart with other data.
    ///
    /// #### Parameters
    ///
    /// - `cats`: categories
    ///
    /// - `names`: series names
    ///
    /// - `data`: one row per series
    ///
    /// #### Returns
    ///
    /// the chart
    public ChartElement withData(String[] cats, String[] names, double[][] data) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, stacked,
                legend, cats, names, data, colors, view3D, percent).keepStyle(style);
    }

    /// This chart as another kind.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of the kind constants
    ///
    /// #### Returns
    ///
    /// the chart
    public ChartElement withKind(String value) {
        return new ChartElement(id, name, value, x, y, width, height, rotation, title, stacked,
                legend, categories, seriesNames, values, colors, view3D, percent).keepStyle(style);
    }

    /// This chart with a title.
    ///
    /// #### Parameters
    ///
    /// - `value`: the title, or null
    ///
    /// #### Returns
    ///
    /// the chart
    public ChartElement withTitle(String value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, value, stacked,
                legend, categories, seriesNames, values, colors, view3D, percent).keepStyle(style);
    }

    /// This chart stacked or side by side.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to stack
    ///
    /// #### Returns
    ///
    /// the chart
    public ChartElement withStacked(boolean value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, value,
                legend, categories, seriesNames, values, colors, view3D, percent).keepStyle(style);
    }

    /// This chart with series colors.
    ///
    /// #### Parameters
    ///
    /// - `value`: 0xRRGGBB per series, or null
    ///
    /// #### Returns
    ///
    /// the chart
    public ChartElement withColors(int[] value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, stacked,
                legend, categories, seriesNames, values, value, view3D, percent).keepStyle(style);
    }

    /// A live `Chart` component showing this data. Each call makes a new one; a slide show
    /// places it over the slide so the audience gets tooltips and the entrance animation.
    ///
    /// #### Returns
    ///
    /// the chart
    /// A copy whose stacked series are drawn as shares of each category's total, or as
    /// their values when `value` is false.
    public ChartElement withPercent(boolean value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, stacked,
                legend, categories, seriesNames, values, colors, view3D, value).keepStyle(style);
    }

    /// A copy drawn in three dimensions with the given view, or flat when it is null.
    public ChartElement withView3D(View3D value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, stacked,
                legend, categories, seriesNames, values, colors, value, percent).keepStyle(style);
    }

    /// True when the chart is drawn in three dimensions: it has a view, and its kind has a
    /// 3D form.
    public boolean is3D() {
        return view3D != null && painterKind() != null;
    }

    // the Chart3DPainter kind this chart is drawn as, or null when it has no 3D form
    private String painterKind() {
        if (COLUMN.equals(kind)) {
            return Chart3DPainter.COLUMN;
        }
        if (BAR.equals(kind)) {
            return Chart3DPainter.BAR;
        }
        if (LINE.equals(kind)) {
            return Chart3DPainter.LINE;
        }
        if (AREA.equals(kind)) {
            return Chart3DPainter.AREA;
        }
        if (PIE.equals(kind)) {
            return Chart3DPainter.PIE;
        }
        if (DOUGHNUT.equals(kind)) {
            return Chart3DPainter.DOUGHNUT;
        }
        return null;
    }

    /// The chart drawn in three dimensions on an image of the given size, or null when it
    /// is flat (see `is3D`).
    public com.codename1.ui.Image to3DImage(int w, int h) {
        if (!is3D()) {
            return null;
        }
        int[] c = null;
        if (colors != null) {
            c = new int[colors.length];
            for (int i = 0; i < c.length; i++) {
                c[i] = colors[i] < 0 ? -1 : colors[i] & 0xffffff;
            }
        }
        Chart frame = toChart();
        frame.setAnimationDuration(0);
        return Chart3DPainter.toImage(w, h, frame, painterKind(), view3D, values, c, stacked,
                percent, categories);
    }

    public Chart toChart() {
        Chart c = new Chart();
        if (title != null && title.length() > 0) {
            c.setTitle(title);
        }
        c.setLegendPosition(!legend ? Chart.LEGEND_NONE
                : style.legendPosition >= 0 ? style.legendPosition : Chart.LEGEND_BOTTOM);
        if (PIE.equals(kind) || DOUGHNUT.equals(kind)) {
            if (values.length > 0) {
                PieSeries p = new PieSeries(seriesNames[0]);
                p.setData(labels(values[0].length), values[0]);
                if (DOUGHNUT.equals(kind)) {
                    p.setInnerRadius(0.5f);
                }
                int[] pc = pieColors();
                if (pc != null) {
                    p.setColors(pc);
                }
                p.setShowValues(style.showValues);
                if (style.explosion != null) {
                    p.setExplosion(style.explosion);
                }
                String lp = style.labelPosition;
                if ("ctr".equals(lp) || "inEnd".equals(lp) || "inBase".equals(lp)) {
                    p.setLabelMode(PieSeries.LABELS_INSIDE);
                } else if ("outEnd".equals(lp) || "bestFit".equals(lp) || style.showCategory) {
                    // names are drawn only outside the pie
                    p.setLabelMode(PieSeries.LABELS_OUTSIDE);
                }
                c.addSeries(p);
            }
            return c;
        }
        if (RADAR.equals(kind)) {
            for (int i = 0; i < values.length; i++) {
                RadarSeries r = new RadarSeries(seriesNames[i], labels(values[i].length));
                r.setValues(values[i]);
                color(r, i);
                c.addSeries(r);
            }
            return c;
        }
        if (HISTOGRAM.equals(kind)) {
            c.setXAxis(new NumberAxis(Axis.BOTTOM));
            c.setYAxis(valueAxis(Axis.LEFT, style.primaryAxis));
            axes(c);
            for (int i = 0; i < values.length; i++) {
                HistogramSeries h = new HistogramSeries(seriesNames[i]);
                h.setSamples(values[i], 0);
                h.setShowValues(style.showValues);
                color(h, i);
                c.addSeries(h);
            }
            return c;
        }
        if (SCATTER.equals(kind) || BUBBLE.equals(kind)) {
            c.setXAxis(new NumberAxis(Axis.BOTTOM));
            c.setYAxis(valueAxis(Axis.LEFT, style.primaryAxis));
            axes(c);
            double[] xs = xValues();
            for (int i = 0; i < values.length; i++) {
                int n = Math.min(xs.length, values[i].length);
                double[] px = new double[n];
                double[] py = new double[n];
                System.arraycopy(xs, 0, px, 0, n);
                System.arraycopy(values[i], 0, py, 0, n);
                ScatterSeries s = new ScatterSeries(seriesNames[i]);
                double[][] bs = style.bubbleSizes;
                s.setData(px, py, bs != null && i < bs.length ? bs[i] : null);
                s.setShowValues(style.showValues);
                color(s, i);
                c.addSeries(s);
                extras(c, i, px, px, py, false);
            }
            return c;
        }
        c.setXAxis(new CategoryAxis(Axis.BOTTOM, labels(maxLength())));
        c.setYAxis(valueAxis(Axis.LEFT, style.primaryAxis));
        axes(c);
        if (style.min == null && drawsBarsOrAreas()) {
            // a bar's length is its value, so the value axis starts at zero unless the user
            // set a minimum: from 12.5 a 14 reads as twice a 13
            c.getYAxis().setIncludeZero(true);
        }
        if (BAR.equals(kind)) {
            c.setRotated(true);
        }
        boolean[] second = style.secondary;
        boolean anySecond = false;
        for (int i = 0; second != null && i < second.length && i < values.length; i++) {
            anySecond |= second[i];
        }
        if (anySecond) {
            AxisStyle as = style.secondaryAxis;
            Axis a2 = valueAxis(Axis.RIGHT, as);
            if (as != null) {
                if (as.title != null) {
                    a2.setTitle(as.title);
                }
                if (as.min != null || as.max != null) {
                    a2.setRange(as.min, as.max);
                }
            }
            a2.setGridVisible(false);
            c.setSecondaryYAxis(a2);
        }
        double[][] data = percent ? Chart3DPainter.shares(values) : values;
        for (int i = 0; i < data.length; i++) {
            String k = kindOf(i);
            // stacking belongs to the chart's own kind; a combo's other series stand alone
            boolean stack = stacked && k.equals(kind);
            com.codename1.ui.chart.Series made;
            if (LINE.equals(k) || AREA.equals(k)) {
                LineSeries l = new LineSeries(seriesNames[i]);
                l.setData(null, data[i]);
                l.setMarkers(LINE.equals(k));
                if (AREA.equals(k)) {
                    l.setFilled(true);
                    if (stack) {
                        l.setStackGroup("stack");
                    }
                }
                made = l;
            } else {
                int[][] spc = style.seriesPointColors;
                int[] pc = spc != null && i < spc.length ? spc[i] : null;
                BarSeries b = pc != null || style.showCategory
                        ? new SlideBarSeries(seriesNames[i], pc,
                        style.showCategory ? labels(data[i].length) : null, style.showValues)
                        : new BarSeries(seriesNames[i]);
                int[] ge = style.gradientEnds;
                if (ge != null && i < ge.length && ge[i] >= 0) {
                    b.setGradientColor(ge[i]);
                }
                int lp = labelPlace();
                if (lp >= 0) {
                    b.setLabelPosition(lp);
                }
                b.setData(null, data[i]);
                if (stack) {
                    b.setStackGroup("stack");
                }
                made = b;
            }
            color(made, i);
            made.setShowValues(style.showValues || style.showCategory && made instanceof BarSeries);
            if (anySecond && i < second.length && second[i]) {
                made.setSecondaryAxis(true);
            }
            c.addSeries(made);
            boolean sec = anySecond && i < second.length && second[i];
            double[] xs = new double[data[i].length];
            for (int j = 0; j < xs.length; j++) {
                // Office fits a category chart's trendline against 1, 2, 3...
                xs[j] = j + 1;
            }
            extras(c, i, xs, null, data[i], sec);
        }
        return c;
    }

    // the trendlines and error bars of series `i`, plotted at `px` (null for 0, 1, 2...)
    // and fitted against `fitX`
    private void extras(Chart c, int i, double[] fitX, double[] px, double[] y,
            boolean secondaryAxis) {
        ChartTrends.Trend[][] tr = style.trends;
        if (tr != null && i < tr.length && tr[i] != null) {
            for (ChartTrends.Trend t : tr[i]) {
                LineSeries l = new LineSeries(t.label(seriesNames[i]));
                l.setData(px, ChartTrends.fit(t, fitX, y));
                l.setMarkers(false);
                color(l, i);
                l.setSecondaryAxis(secondaryAxis);
                c.addSeries(l);
            }
        }
        ChartTrends.ErrorBars[] eb = style.errorBars;
        if (eb != null && i < eb.length && eb[i] != null) {
            double[][] lh = eb[i].bounds(y);
            ErrorBarSeries e = new ErrorBarSeries(seriesNames[i]);
            e.setIntervals(px, y, lh[0], lh[1]);
            e.setMarkers(false);
            e.setSecondaryAxis(secondaryAxis);
            c.addSeries(e);
        }
    }

    // a bar's value label place from the file's c:dLblPos, or -1 for the default
    private int labelPlace() {
        String p = style.labelPosition;
        if ("ctr".equals(p) || "inEnd".equals(p) || "inBase".equals(p)) {
            return BarSeries.LABELS_INSIDE;
        }
        return "outEnd".equals(p) ? BarSeries.LABELS_OUTSIDE : -1;
    }

    // whether any series is drawn as bars, columns or an area, whose size is its value
    private boolean drawsBarsOrAreas() {
        for (int i = 0; i < Math.max(1, values.length); i++) {
            String k = kindOf(i);
            if (COLUMN.equals(k) || BAR.equals(k) || AREA.equals(k)) {
                return true;
            }
        }
        return false;
    }

    // the kind series `i` is drawn as: its own in a combo chart, else the chart's
    private String kindOf(int i) {
        String[] k = style.seriesKinds;
        return k != null && i < k.length && k[i] != null ? k[i] : kind;
    }

    // a value axis carrying the major unit and number format a file gave it
    private static Axis valueAxis(int position, AxisStyle as) {
        Axis a = as != null && as.majorUnit != null
                ? new UnitAxis(position, as.majorUnit.doubleValue()) : new NumberAxis(position);
        ChartNumberFormat f = as == null ? null : ChartNumberFormat.parse(as.format);
        if (f != null) {
            a.setFormatter(f);
        }
        return a;
    }

    // the axis titles, scale and grid a file gave the chart
    private void axes(Chart c) {
        if (style.categoryTitle != null) {
            c.getXAxis().setTitle(style.categoryTitle);
        }
        Axis v = c.getYAxis();
        if (style.valueTitle != null) {
            v.setTitle(style.valueTitle);
        }
        if ((style.min != null || style.max != null) && !percent) {
            v.setRange(style.min, style.max);
        }
        if (style.grid != null) {
            v.setGridVisible(style.grid.booleanValue());
        }
    }

    // a pie's slice colors: the per-point colors over the series colors
    private int[] pieColors() {
        int[] pc = style.pointColors;
        if (pc == null) {
            return colors != null && colors.length > 0 ? colors : null;
        }
        int n = values.length > 0 ? values[0].length : 0;
        int[] out = new int[Math.max(n, pc.length)];
        for (int i = 0; i < out.length; i++) {
            int base = colors != null && colors.length > 0 ? colors[i % colors.length]
                    : DEFAULT_SLICES[i % DEFAULT_SLICES.length];
            out[i] = i < pc.length && pc[i] >= 0 ? pc[i] : base;
        }
        return out;
    }

    // Office's default accent colors, for a pie slice a file colored only some of
    private static final int[] DEFAULT_SLICES = {0x4472C4, 0xED7D31, 0xA5A5A5, 0xFFC000,
        0x5B9BD5, 0x70AD47};

    private void color(com.codename1.ui.chart.Series s, int i) {
        int col = seriesColor(i);
        if (col >= 0) {
            s.setColor(col);
        }
    }

    private int maxLength() {
        int n = categories.length;
        for (double[] v : values) {
            n = Math.max(n, v.length);
        }
        return n;
    }

    /// The category labels, padded with numbers to `n`.
    private String[] labels(int n) {
        String[] l = new String[Math.max(n, categories.length)];
        for (int i = 0; i < l.length; i++) {
            l[i] = i < categories.length ? categories[i] : String.valueOf(i + 1);
        }
        return l;
    }

    @Override
    public SlideElement withTransform(float nx, float ny, float nw, float nh, float rot,
            boolean fh, boolean fv) {
        return new ChartElement(id, name, kind, nx, ny, nw, nh, rot, title, stacked, legend,
                categories, seriesNames, values, colors, view3D, percent).keepObject(object).keepStyle(style);
    }

    @Override
    public SlideElement withId(String value) {
        return new ChartElement(value, name, kind, x, y, width, height, rotation, title,
                stacked, legend, categories, seriesNames, values, colors, view3D, percent)
                .keepObject(object).keepStyle(style);
    }

    // set only on a fresh copy, by withOdfObject and keepObject, before anyone else holds it;
    // every change to what the chart shows makes a copy without it
    private PictureElement.OdfObject object;

    // set only on a fresh copy, like `object`; carried by every copy
    private Style style = Style.NONE;

    private ChartElement keepStyle(Style value) {
        style = value == null ? Style.NONE : value;
        return this;
    }

    /// This chart with the presentation details a file gave it: legend place, data
    /// labels, axis titles, scale and grid, per-point colors and bubble sizes.
    ChartElement withStyle(Style value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title, stacked,
                legend, categories, seriesNames, values, colors, view3D, percent)
                .keepObject(object).keepStyle(value);
    }

    // the series colors as given, null when the theme's; the constructor copies it again
    int[] rawColors() {
        return colors;
    }

    Style getStyle() {
        return style;
    }

    /// How a chart read from a file is presented, beyond its data. Immutable; a field that
    /// is null or negative means the chart library's default.
    static final class Style {
        static final Style NONE = new Style(-1, false, null, null, null, null, null, null, null);

        /// One of the `Chart.LEGEND_*` constants, or -1 for the default.
        final int legendPosition;
        /// Whether values are printed on the data.
        final boolean showValues;
        /// The value axis' lowest and highest values, or null for automatic.
        final Double min;
        final Double max;
        /// The category and value axis titles.
        final String categoryTitle;
        final String valueTitle;
        /// Whether value gridlines are drawn, or null for the default.
        final Boolean grid;
        /// One 0xRRGGBB per point of a pie, or -1 for the series color.
        final int[] pointColors;
        /// One row of bubble sizes per series, or null.
        final double[][] bubbleSizes;

        /// Per series, the series' own kind in a combo chart, or null for the chart's kind.
        final String[] seriesKinds;
        /// Per series, true when it is plotted against the secondary value axis.
        final boolean[] secondary;
        /// The primary value axis' number format and major unit, or null.
        final AxisStyle primaryAxis;
        /// The secondary value axis of a combo chart, or null.
        final AxisStyle secondaryAxis;
        /// Per series, one 0xRRGGBB per point, or -1 for the series color.
        final int[][] seriesPointColors;
        /// The data labels' place, as a `c:dLblPos` value such as `inEnd` or `outEnd`, or null.
        final String labelPosition;
        /// Whether data labels name their category.
        final boolean showCategory;
        /// Per series, the 0xRRGGBB a gradient fill ends at, or -1 for a flat fill.
        final int[] gradientEnds;
        /// Per series, its trendlines, or null.
        final ChartTrends.Trend[][] trends;
        /// Per series, its value error bars, or null.
        final ChartTrends.ErrorBars[] errorBars;
        /// One share of the radius per pie slice it is pulled out by, or null.
        final float[] explosion;

        Style(int legendPosition, boolean showValues, Double min, Double max,
                String categoryTitle, String valueTitle, Boolean grid, int[] pointColors,
                double[][] bubbleSizes) {
            this(legendPosition, showValues, min, max, categoryTitle, valueTitle, grid,
                    pointColors, bubbleSizes, null, null, null, null, null, null, false, null, null, null, null);
        }

        Style(int legendPosition, boolean showValues, Double min, Double max,
                String categoryTitle, String valueTitle, Boolean grid, int[] pointColors,
                double[][] bubbleSizes, String[] seriesKinds, boolean[] secondary,
                AxisStyle primaryAxis, AxisStyle secondaryAxis, int[][] seriesPointColors,
                String labelPosition, boolean showCategory, int[] gradientEnds,
                ChartTrends.Trend[][] trends, ChartTrends.ErrorBars[] errorBars,
                float[] explosion) {
            this.legendPosition = legendPosition;
            this.showValues = showValues;
            this.min = min;
            this.max = max;
            this.categoryTitle = categoryTitle;
            this.valueTitle = valueTitle;
            this.grid = grid;
            this.pointColors = pointColors;
            this.bubbleSizes = bubbleSizes;
            this.seriesKinds = seriesKinds;
            this.secondary = secondary;
            this.primaryAxis = primaryAxis;
            this.secondaryAxis = secondaryAxis;
            this.seriesPointColors = seriesPointColors;
            this.labelPosition = labelPosition;
            this.showCategory = showCategory;
            this.gradientEnds = gradientEnds;
            this.trends = trends;
            this.errorBars = errorBars;
            this.explosion = explosion;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Style)) {
                return false;
            }
            Style t = (Style) o;
            return legendPosition == t.legendPosition && showValues == t.showValues
                    && same(min, t.min) && same(max, t.max)
                    && same(categoryTitle, t.categoryTitle) && same(valueTitle, t.valueTitle)
                    && same(grid, t.grid) && java.util.Arrays.equals(pointColors, t.pointColors)
                    && java.util.Arrays.deepEquals(bubbleSizes, t.bubbleSizes)
                    && java.util.Arrays.equals(seriesKinds, t.seriesKinds)
                    && java.util.Arrays.equals(secondary, t.secondary)
                    && same(primaryAxis, t.primaryAxis) && same(secondaryAxis, t.secondaryAxis)
                    && java.util.Arrays.deepEquals(seriesPointColors, t.seriesPointColors)
                    && same(labelPosition, t.labelPosition) && showCategory == t.showCategory
                    && java.util.Arrays.equals(gradientEnds, t.gradientEnds)
                    && java.util.Arrays.deepEquals(trends, t.trends)
                    && java.util.Arrays.equals(errorBars, t.errorBars)
                    && java.util.Arrays.equals(explosion, t.explosion);
        }

        @Override
        public int hashCode() {
            return legendPosition * 31 + (showValues ? 1 : 0);
        }

        static boolean same(Object a, Object b) {
            return a == null ? b == null : a.equals(b);
        }
    }

    /// A value axis' scale and labels as a file gave them. Immutable; null fields mean the
    /// chart library's default.
    static final class AxisStyle {
        final Double min;
        final Double max;
        /// The distance between major ticks.
        final Double majorUnit;
        /// The spreadsheet number format of the labels.
        final String format;
        final String title;

        AxisStyle(Double min, Double max, Double majorUnit, String format, String title) {
            this.min = min;
            this.max = max;
            this.majorUnit = majorUnit;
            this.format = format;
            this.title = title;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof AxisStyle)) {
                return false;
            }
            AxisStyle t = (AxisStyle) o;
            return Style.same(min, t.min) && Style.same(max, t.max)
                    && Style.same(majorUnit, t.majorUnit) && Style.same(format, t.format)
                    && Style.same(title, t.title);
        }

        @Override
        public int hashCode() {
            return format == null ? 0 : format.hashCode();
        }
    }

    // a value axis with the major unit a file set, when it gives a sane number of ticks
    static final class UnitAxis extends NumberAxis {
        private final double unit;

        UnitAxis(int position, double unit) {
            super(position);
            this.unit = unit;
        }

        @Override
        public double[] ticks(int maxCount) {
            double lo = getVisibleMin();
            double hi = getVisibleMax();
            if (!(unit > 0) || !(hi >= lo) || (hi - lo) / unit > 200) { //NOPMD LogicInversion - NaN must fall back too
                return super.ticks(maxCount);
            }
            double first = Math.ceil(lo / unit - 1e-9) * unit;
            int n = (int) Math.floor((hi - first) / unit + 1e-9) + 1;
            if (n < 1) {
                return super.ticks(maxCount);
            }
            double[] t = new double[n];
            for (int i = 0; i < n; i++) {
                t[i] = first + i * unit;
            }
            return t;
        }
    }

    // a bar series whose points may each carry their own color, and whose value labels may
    // name their category
    static final class SlideBarSeries extends BarSeries {
        private final int[] pointColors;
        private final String[] categoryNames;
        private final boolean withValue;

        SlideBarSeries(String name, int[] pointColors, String[] categoryNames,
                boolean withValue) {
            super(name);
            this.pointColors = pointColors;
            this.categoryNames = categoryNames;
            this.withValue = withValue;
        }

        @Override
        protected int colorAt(ChartContext ctx, int i) {
            return pointColors != null && i >= 0 && i < pointColors.length && pointColors[i] >= 0
                    ? pointColors[i] : getColor();
        }

        @Override
        protected String formatLabel(ChartContext ctx, int i, double value) {
            String v = formatValue(ctx, value);
            if (categoryNames == null || i < 0 || i >= categoryNames.length) {
                return v;
            }
            return withValue ? categoryNames[i] + ", " + v : categoryNames[i];
        }
    }

    private ChartElement keepObject(PictureElement.OdfObject value) {
        object = value;
        return this;
    }

    /// This chart with the parts of the OpenDocument chart object it was read from -- its
    /// styles, metadata and replacement image -- written back while the chart is unchanged.
    ChartElement withOdfObject(PictureElement.OdfObject value) {
        return new ChartElement(id, name, kind, x, y, width, height, rotation, title,
                stacked, legend, categories, seriesNames, values, colors, view3D, percent).keepObject(value).keepStyle(style);
    }

    PictureElement.OdfObject getOdfObject() {
        return object;
    }

    @Override
    public String plainText() {
        StringBuilder sb = new StringBuilder(title == null ? "" : title);
        for (String name : seriesNames) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(name);
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ChartElement)) {
            return false;
        }
        ChartElement c = (ChartElement) o;
        if (!sameFrame(c) || !kind.equals(c.kind) || stacked != c.stacked || percent != c.percent
                || legend != c.legend || !style.equals(c.style)
                || (view3D == null ? c.view3D != null : !view3D.equals(c.view3D))
                || (title == null ? c.title != null : !title.equals(c.title))
                || categories.length != c.categories.length || values.length != c.values.length) {
            return false;
        }
        for (int i = 0; i < categories.length; i++) {
            if (!categories[i].equals(c.categories[i])) {
                return false;
            }
        }
        for (int i = 0; i < values.length; i++) {
            if (!seriesNames[i].equals(c.seriesNames[i]) || values[i].length != c.values[i].length
                    || seriesColor(i) != c.seriesColor(i)) {
                return false;
            }
            for (int j = 0; j < values[i].length; j++) {
                if (Double.doubleToLongBits(values[i][j])
                        != Double.doubleToLongBits(c.values[i][j])) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        return (frameHash() * 31 + kind.hashCode() + values.length) * 31
                + (view3D == null ? 0 : view3D.hashCode());
    }
}
