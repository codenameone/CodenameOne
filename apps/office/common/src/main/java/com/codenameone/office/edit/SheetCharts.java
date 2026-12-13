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

import com.codename1.charts.ChartComponent;
import com.codename1.charts.models.CategorySeries;
import com.codename1.charts.models.XYMultipleSeriesDataset;
import com.codename1.charts.models.XYSeries;
import com.codename1.charts.renderers.DefaultRenderer;
import com.codename1.charts.renderers.SimpleSeriesRenderer;
import com.codename1.charts.renderers.XYMultipleSeriesRenderer;
import com.codename1.charts.renderers.XYSeriesRenderer;
import com.codename1.charts.views.AbstractChart;
import com.codename1.charts.views.BarChart;
import com.codename1.charts.views.BubbleChart;
import com.codename1.charts.views.CombinedXYChart;
import com.codename1.charts.views.LineChart;
import com.codename1.charts.views.PieChart;
import com.codename1.charts.views.ScatterChart;
import com.codename1.charts.views.PointStyle;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.List;

/// The chart commands of a sheet, and the charts' pictures: a `SheetChart` drawn with
/// `com.codename1.charts` from the cells it names.
public final class SheetCharts {
    // indexed by the SheetChart type
    static final String[] TYPES = {"Column", "Bar", "Line", "Pie", "Scatter", "Area", "Bubble", "Radar", "Histogram",
        "Combo (columns and line)"};
    private static final String[] IDS = {"chart.column", "chart.bar", "chart.line", "chart.pie", "chart.scatter",
        "chart.area", "chart.bubble", "chart.radar", "chart.histogram", "chart.combo"};
    private static final char[] ICONS = {FontImage.MATERIAL_BAR_CHART, FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT,
        FontImage.MATERIAL_SHOW_CHART, FontImage.MATERIAL_PIE_CHART, FontImage.MATERIAL_SCATTER_PLOT,
        FontImage.MATERIAL_AREA_CHART, FontImage.MATERIAL_BUBBLE_CHART, FontImage.MATERIAL_RADAR,
        FontImage.MATERIAL_EQUALIZER, FontImage.MATERIAL_MULTILINE_CHART};
    // series colours, readable on a light page and a dark one
    private static final int[] COLORS = {0x3b82f6, 0xf97316, 0x10b981, 0xa855f7, 0xef4444, 0x14b8a6, 0xeab308,
        0x6366f1};

    private final ChartGrid grid;

    // the sheet the grid shows now: a sheet tab changes it under the commands
    private Sheet sheet() {
        return grid.getSheet();
    }

    private SheetCharts(ChartGrid grid) {
        this.grid = grid;
    }

    /// Adds the chart commands to `set`; a grid that draws no charts gets none.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `grid`: the grid
    ///
    /// - `sheet`: its sheet
    public static void register(CommandSet set, DataGrid grid) {
        if (grid instanceof ChartGrid) {
            new SheetCharts((ChartGrid) grid).add(set);
        }
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> SheetData.selectedRow(grid) >= 0 && grid.getSelectedColumn() >= 0;
        String noCell = "Select a cell in the data to chart";
        set.add(new OfficeCommand("chart.insert", "Insert", "Chart", "Chart...", FontImage.MATERIAL_INSERT_CHART,
                a -> chooseType()).enabledWhen(cell, noCell));
        for (int i = 0; i < IDS.length; i++) {
            final int type = i;
            set.add(new OfficeCommand(IDS[i], "Insert", "Chart", TYPES[i] + " chart", ICONS[i], a -> insert(type))
                    .hide().enabledWhen(() -> grid.getSelectedChart() >= 0 || cell.test(), noCell));
        }
        set.add(new OfficeCommand("chart.edit", "Insert", "Chart", "Edit chart", FontImage.MATERIAL_EDIT,
                a -> edit()).enabledWhen(() -> grid.getSelectedChart() >= 0, "Tap a chart first"));
    }

    private void chooseType() {
        Runnable[] picks = new Runnable[TYPES.length];
        for (int i = 0; i < picks.length; i++) {
            final int type = i;
            picks[i] = () -> insert(type);
        }
        Ask.choose(grid, "Chart", TYPES, -1, picks);
    }

    /// A chart of `type`: the selected chart turned into one, or a new chart of the data
    /// around the selected cell.
    void insert(int type) {
        List<SheetChart> all = sheet().getCharts();
        int selected = grid.getSelectedChart();
        if (selected >= 0 && selected < all.size()) {
            all.set(selected, all.get(selected).withType(type));
            sheet().setCharts(all);
            return;
        }
        int r = SheetData.selectedRow(grid);
        int c = grid.getSelectedColumn();
        if (r < 0 || c < 0) {
            return;
        }
        int[] block = region(r, c);
        if (block.length == 0) {
            Ask.tell("Chart", "There is nothing to chart here. Select a cell in a block of numbers.");
            return;
        }
        int[] sel = grid.getSelectedRows();
        if (sel != null && sel.length > 1) {
            int first = Integer.MAX_VALUE;
            int last = -1;
            for (int v : sel) {
                int s = SheetData.sheetRow(grid, v);
                if (s >= 0) {
                    first = Math.min(first, s);
                    last = Math.max(last, s);
                }
            }
            if (last >= first) {
                block[0] = first;
                block[2] = last;
            }
        }
        SheetChart chart = new SheetChart(type, block[0], block[1], block[2], block[3]);
        // beside the data when it fits on the screen, as on a desktop; under it on a phone,
        // where beside it would start off the right edge
        int fit = grid.getFittingColumns();
        if (chart.getColumn() + chart.getColumns() > fit) {
            chart = chart.withPlace(block[2] + 2, block[1], 10, Math.max(2, fit - block[1]));
        }
        sheet().addChart(chart);
        grid.selectChart(sheet().getCharts().size() - 1);
    }

    private void edit() {
        final int index = grid.getSelectedChart();
        final List<SheetChart> all = sheet().getCharts();
        if (index < 0 || index >= all.size()) {
            return;
        }
        final SheetChart chart = all.get(index);
        String[] labels = {"Title...", "Bigger", "Smaller", "Move right", "Move down", "Remove chart",
            "Side by side", "Stacked", "Stacked to 100%", "No trendline", "Linear trendline",
            "Exponential trendline", "Moving average trendline", chart.isDataLabels() ? "Hide values" : "Show values"};
        Runnable[] actions = new Runnable[labels.length];
        int[] groupings = {SheetChart.STANDARD, SheetChart.STACKED, SheetChart.PERCENT_STACKED};
        for (int i = 0; i < 3; i++) {
            final int g = groupings[i];
            actions[6 + i] = () -> replace(index, chart.withGrouping(g));
        }
        int[] trends = {SheetChart.TREND_NONE, SheetChart.TREND_LINEAR, SheetChart.TREND_EXPONENTIAL,
            SheetChart.TREND_MOVING_AVERAGE};
        for (int i = 0; i < 4; i++) {
            final int t = trends[i];
            actions[9 + i] = () -> replace(index, chart.withTrendline(t, chart.getTrendPeriod()));
        }
        actions[13] = () -> replace(index, chart.withDataLabels(!chart.isDataLabels()));
        actions[0] = () -> {
            String t = Ask.value("Chart title", "Title", chart.getTitle() == null ? "" : chart.getTitle());
            if (t != null) {
                replace(index, chart.withTitle(t));
            }
        };
        actions[1] = () -> replace(index, chart.withPlace(chart.getRow(), chart.getColumn(),
                chart.getRows() + 3, chart.getColumns() + 1));
        actions[2] = () -> replace(index, chart.withPlace(chart.getRow(), chart.getColumn(),
                Math.max(4, chart.getRows() - 3), Math.max(2, chart.getColumns() - 1)));
        actions[3] = () -> replace(index, chart.withPlace(chart.getRow(), chart.getColumn() + 1,
                chart.getRows(), chart.getColumns()));
        actions[4] = () -> replace(index, chart.withPlace(chart.getRow() + 1, chart.getColumn(),
                chart.getRows(), chart.getColumns()));
        actions[5] = () -> {
            List<SheetChart> next = sheet().getCharts();
            next.remove(index);
            grid.selectChart(-1);
            sheet().setCharts(next);
        };
        Ask.choose(grid, "Chart", labels, -1, actions);
    }

    private void replace(int index, SheetChart chart) {
        List<SheetChart> next = sheet().getCharts();
        if (index < next.size()) {
            next.set(index, chart);
            sheet().setCharts(next);
        }
    }

    /// The block of filled cells around `row`, `column`, as a spreadsheet's current region:
    /// grown while a filled cell touches its edge. Answers first row, first column, last row,
    /// last column, or an empty array when the cell and its neighbours are empty.
    int[] region(int row, int column) {
        int top = row;
        int left = column;
        int bottom = row;
        int right = column;
        if (empty(row, column) && !touches(top, left, bottom, right)) {
            return new int[0];
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            if (top > 0 && rowFilled(top - 1, left - 1, right + 1)) {
                top--;
                grew = true;
            }
            if (rowFilled(bottom + 1, left - 1, right + 1) && bottom + 1 < sheet().getUsedRowCount()) {
                bottom++;
                grew = true;
            }
            if (left > 0 && columnFilled(left - 1, top - 1, bottom + 1)) {
                left--;
                grew = true;
            }
            if (columnFilled(right + 1, top - 1, bottom + 1) && right + 1 < sheet().getUsedColumnCount()) {
                right++;
                grew = true;
            }
        }
        return new int[] {top, left, bottom, right};
    }

    private boolean touches(int top, int left, int bottom, int right) {
        return rowFilled(top - 1, left - 1, right + 1) || rowFilled(bottom + 1, left - 1, right + 1)
                || columnFilled(left - 1, top, bottom) || columnFilled(right + 1, top, bottom);
    }

    private boolean rowFilled(int r, int from, int to) {
        if (r < 0) {
            return false;
        }
        for (int c = Math.max(0, from); c <= to; c++) {
            if (!empty(r, c)) {
                return true;
            }
        }
        return false;
    }

    private boolean columnFilled(int c, int from, int to) {
        if (c < 0) {
            return false;
        }
        for (int r = Math.max(0, from); r <= to; r++) {
            if (!empty(r, c)) {
                return true;
            }
        }
        return false;
    }

    private boolean empty(int r, int c) {
        if (r >= sheet().getUsedRowCount() || c >= sheet().getUsedColumnCount()) {
            return true;
        }
        Object v = sheet().getCellValue(r, c);
        return v == null || v instanceof String && ((String) v).length() == 0;
    }

    // ---- drawing

    /// The picture of `chart` from the cells of `sheet` as they are now, its text in `ink`.
    ///
    /// #### Parameters
    ///
    ///
    /// - `chart`: the chart
    ///
    /// - `ink`: the colour of titles, labels and axes
    ///
    /// - `paper`: the colour behind the chart
    ///
    /// #### Returns
    ///
    /// a component that draws it
    static ChartComponent picture(Sheet sheet, SheetChart chart, int ink, int paper) {
        int r0 = chart.getFirstRow();
        int c0 = chart.getFirstColumn();
        int r1 = chart.getLastRow();
        int c1 = chart.getLastColumn();
        int type = chart.getType();
        boolean xy = type == SheetChart.SCATTER || type == SheetChart.BUBBLE;
        // a text top row names the series; a text left column labels the categories
        boolean header = r1 > r0 && isText(sheet, r0, c1) || r1 > r0 && isText(sheet, r0, c0) && c1 > c0
                && !isNumber(sheet, r0, c1);
        boolean labels = c1 > c0 && (isText(sheet, header ? r0 + 1 : r0, c0) || xy);
        int dataTop = header ? r0 + 1 : r0;
        int dataLeft = labels ? c0 + 1 : c0;
        float text = Math.max(10, com.codename1.ui.CN.convertToPixels(2.2f));
        AbstractChart view;
        if (type == SheetChart.PIE) {
            CategorySeries s = new CategorySeries(chart.getTitle() == null ? "" : chart.getTitle());
            DefaultRenderer rr = new DefaultRenderer();
            for (int r = dataTop; r <= r1; r++) {
                double v = number(sheet, r, dataLeft);
                if (v > 0) {
                    s.add(labels ? display(sheet, r, c0) : String.valueOf(r + 1), v);
                    SimpleSeriesRenderer one = new SimpleSeriesRenderer();
                    one.setColor(0xff000000 | COLORS[(r - dataTop) % COLORS.length]);
                    rr.addSeriesRenderer(one);
                }
            }
            style(rr, chart, ink, paper, text);
            rr.setShowLegend(true);
            rr.setDisplayValues(chart.isDataLabels());
            view = new PieChart(s, rr);
        } else if (type == SheetChart.RADAR) {
            view = radar(sheet, chart, header, labels, dataTop, dataLeft, ink, paper, text);
        } else {
            view = xyPicture(sheet, chart, header, labels, dataTop, dataLeft, ink, paper, text);
        }
        ChartComponent cc = new ChartComponent(view);
        cc.getAllStyles().setBgTransparency(0);
        return cc;
    }

    // a radar: one closed line per series over an axis per category, scaled to the largest value
    @SuppressWarnings("deprecation")
    private static AbstractChart radar(Sheet sheet, SheetChart chart, boolean header, boolean labels, int dataTop,
            int dataLeft, int ink, int paper, float text) {
        int r1 = chart.getLastRow();
        int c0 = chart.getFirstColumn();
        double max = 0;
        for (int c = dataLeft; c <= chart.getLastColumn(); c++) {
            for (int r = dataTop; r <= r1; r++) {
                max = Math.max(max, number(sheet, r, c));
            }
        }
        com.codename1.charts.models.AreaSeries area = new com.codename1.charts.models.AreaSeries();
        DefaultRenderer rr = new DefaultRenderer();
        for (int c = dataLeft; c <= chart.getLastColumn(); c++) {
            CategorySeries s = new CategorySeries(header ? display(sheet, chart.getFirstRow(), c)
                    : "Series " + (c - dataLeft + 1));
            for (int r = dataTop; r <= r1; r++) {
                double v = number(sheet, r, c);
                s.add(labels ? display(sheet, r, c0) : String.valueOf(r + 1), max <= 0 ? 0 : Math.max(0, v) / max);
            }
            area.addSeries(s);
            XYSeriesRenderer one = new XYSeriesRenderer();
            one.setColor(0xff000000 | COLORS[(c - dataLeft) % COLORS.length]);
            one.setLineWidth(3);
            rr.addSeriesRenderer(one);
        }
        style(rr, chart, ink, paper, text);
        rr.setShowLegend(chart.getLastColumn() > dataLeft);
        return new com.codename1.charts.views.RadarChart(area, rr);
    }

    /// The values of each series: a row per series, a value per category. A stacked chart's
    /// values are the running totals, and a hundred percent one's the share of each
    /// category's total.
    static double[][] stack(double[][] v, int grouping) {
        if (grouping == SheetChart.STANDARD || v.length == 0) {
            return v;
        }
        int n = v[0].length;
        double[][] out = new double[v.length][n];
        for (int i = 0; i < n; i++) {
            double total = 0;
            for (double[] series : v) {
                total += Math.abs(series[i]);
            }
            double sum = 0;
            for (int s = 0; s < v.length; s++) {
                sum += grouping == SheetChart.PERCENT_STACKED ? (total == 0 ? 0 : v[s][i] * 100 / total) : v[s][i];
                out[s][i] = sum;
            }
        }
        return out;
    }

    /// The trendline of `kind` through the points `x`, `y`, at those x; empty when the points
    /// do not have one (an exponential curve takes positive values, a moving average more
    /// points than its period).
    static double[] trend(double[] x, double[] y, int kind, int period) {
        int n = x.length;
        if (kind == SheetChart.TREND_MOVING_AVERAGE) {
            if (n < period) {
                return new double[0];
            }
            double[] out = new double[n];
            for (int i = 0; i < n; i++) {
                if (i < period - 1) {
                    out[i] = Double.NaN;
                    continue;
                }
                double sum = 0;
                for (int k = i - period + 1; k <= i; k++) {
                    sum += y[k];
                }
                out[i] = sum / period;
            }
            return out;
        }
        if (n < 2) {
            return new double[0];
        }
        boolean exp = kind == SheetChart.TREND_EXPONENTIAL;
        double sx = 0;
        double sy = 0;
        double sxx = 0;
        double sxy = 0;
        for (int i = 0; i < n; i++) {
            if (exp && y[i] <= 0) {
                return new double[0];
            }
            double yy = exp ? com.codename1.util.MathUtil.log(y[i]) : y[i];
            sx += x[i];
            sy += yy;
            sxx += x[i] * x[i];
            sxy += x[i] * yy;
        }
        double d = n * sxx - sx * sx;
        if (d == 0) {
            return new double[0];
        }
        double slope = (n * sxy - sx * sy) / d;
        double intercept = (sy - slope * sx) / n;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double line = intercept + slope * x[i];
            out[i] = exp ? com.codename1.util.MathUtil.exp(line) : line;
        }
        return out;
    }

    /// The counts of `values` in equal intervals from the least to the greatest, as
    /// {lower bounds, counts}; the number of intervals is the square root of the count of
    /// values, as Excel picks it, between one and twenty five.
    static double[][] bins(double[] values) {
        if (values.length == 0) {
            return new double[][] {new double[0], new double[0]};
        }
        double min = values[0];
        double max = values[0];
        for (double v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        int k = Math.max(1, Math.min(25, (int) Math.ceil(Math.sqrt(values.length))));
        double width = max == min ? 1 : (max - min) / k;
        double[] lower = new double[k];
        double[] counts = new double[k];
        for (int i = 0; i < k; i++) {
            lower[i] = min + i * width;
        }
        for (double v : values) {
            int i = (int) ((v - min) / width);
            counts[Math.min(k - 1, Math.max(0, i))]++;
        }
        return new double[][] {lower, counts};
    }

    private static AbstractChart xyPicture(Sheet sheet, SheetChart chart, boolean header, boolean labels,
            int dataTop, int dataLeft, int ink, int paper, float text) {
        int type = chart.getType();
        int r0 = chart.getFirstRow();
        int c0 = chart.getFirstColumn();
        int r1 = chart.getLastRow();
        int c1 = chart.getLastColumn();
        boolean scatter = type == SheetChart.SCATTER || type == SheetChart.BUBBLE;
        boolean bubble = type == SheetChart.BUBBLE;
        int points = r1 - dataTop + 1;
        // the columns of the series: every column, every other one for bubbles (their sizes
        // follow), the first alone for a histogram
        int step = bubble ? 2 : 1;
        int lastSeries = type == SheetChart.HISTOGRAM ? dataLeft : c1;
        int count = (lastSeries - dataLeft) / step + 1;
        String[] names = new String[count];
        double[][] values = new double[count][];
        double[] xs = new double[points];
        String[] cats = new String[points];
        for (int r = dataTop; r <= r1; r++) {
            // the x of a scatter is its left column when that holds numbers, else the point's place
            xs[r - dataTop] = scatter && labels && isNumber(sheet, r, c0) ? number(sheet, r, c0) : r - dataTop + 1;
            cats[r - dataTop] = labels ? display(sheet, r, c0) : String.valueOf(r + 1);
        }
        for (int i = 0; i < count; i++) {
            int c = dataLeft + i * step;
            names[i] = header ? display(sheet, r0, c) : "Series " + (i + 1);
            values[i] = new double[points];
            for (int r = dataTop; r <= r1; r++) {
                values[i][r - dataTop] = number(sheet, r, c);
            }
        }
        if (type == SheetChart.HISTOGRAM) {
            double[][] b = bins(values[0]);
            double width = b[0].length > 1 ? b[0][1] - b[0][0] : 1;
            points = b[0].length;
            xs = new double[points];
            cats = new String[points];
            for (int i = 0; i < points; i++) {
                xs[i] = i + 1;
                cats[i] = shortNumber(b[0][i]) + "-" + shortNumber(b[0][i] + width);
            }
            values = new double[][] {b[1]};
        }
        boolean stacks = type == SheetChart.COLUMN || type == SheetChart.BAR || type == SheetChart.LINE
                || type == SheetChart.AREA;
        int grouping = stacks ? chart.getGrouping() : SheetChart.STANDARD;
        double[][] shown = stack(values, grouping);
        boolean combo = type == SheetChart.COMBO && count > 1;
        XYMultipleSeriesDataset data = new XYMultipleSeriesDataset();
        XYMultipleSeriesRenderer rr = new XYMultipleSeriesRenderer(combo ? 2 : 1);
        double min = 0;
        double max = 0;
        double min2 = 0;
        double max2 = 0;
        // a stacked chart draws its totals from the largest down, so each lies over the last
        boolean reverse = grouping != SheetChart.STANDARD && type != SheetChart.LINE;
        java.util.ArrayList<String> kinds = new java.util.ArrayList<String>();
        for (int k = 0; k < count; k++) {
            int i = reverse ? count - 1 - k : k;
            boolean second = combo && i == count - 1;
            XYSeries s;
            if (bubble) {
                com.codename1.charts.models.XYValueSeries vs = new com.codename1.charts.models.XYValueSeries(names[i]);
                int sizeColumn = dataLeft + i * 2 + 1;
                for (int p = 0; p < points; p++) {
                    double size = sizeColumn <= c1 ? number(sheet, dataTop + p, sizeColumn) : values[i][p];
                    vs.add(xs[p], shown[i][p], Math.abs(size));
                }
                s = vs;
            } else {
                s = new XYSeries(names[i], second ? 1 : 0);
                for (int p = 0; p < points; p++) {
                    s.add(xs[p], shown[i][p]);
                }
            }
            for (int p = 0; p < points; p++) {
                if (second) {
                    min2 = Math.min(min2, shown[i][p]);
                    max2 = Math.max(max2, shown[i][p]);
                } else {
                    min = Math.min(min, shown[i][p]);
                    max = Math.max(max, shown[i][p]);
                }
            }
            data.addSeries(s);
            XYSeriesRenderer one = new XYSeriesRenderer();
            int color = 0xff000000 | COLORS[i % COLORS.length];
            one.setColor(color);
            one.setDisplayChartValues(chart.isDataLabels());
            one.setChartValuesTextSize(text * 0.9f);
            String kind = seriesKind(type, second);
            if (LineChart.TYPE.equals(kind)) {
                one.setLineWidth(3);
                if (type == SheetChart.AREA) {
                    XYSeriesRenderer.FillOutsideLine fill = new XYSeriesRenderer.FillOutsideLine(
                            XYSeriesRenderer.FillOutsideLine.Type.BELOW);
                    fill.setColor(0xa0000000 | COLORS[i % COLORS.length]);
                    one.addFillOutsideLine(fill);
                } else {
                    one.setPointStyle(PointStyle.CIRCLE);
                    one.setFillPoints(true);
                }
            } else if (ScatterChart.TYPE.equals(kind)) {
                one.setPointStyle(PointStyle.CIRCLE);
                one.setFillPoints(true);
            }
            rr.addSeriesRenderer(one);
            kinds.add(kind);
        }
        // trendlines, a thin line per series in its colour
        int trendKind = chart.getTrendline();
        if (trendKind != SheetChart.TREND_NONE && grouping == SheetChart.STANDARD && !combo
                && type != SheetChart.HISTOGRAM) {
            for (int i = 0; i < count; i++) {
                double[] t = trend(xs, values[i], trendKind, chart.getTrendPeriod());
                if (t.length == 0) {
                    continue;
                }
                XYSeries s = new XYSeries("Trend " + names[i]);
                for (int p = 0; p < points; p++) {
                    if (!Double.isNaN(t[p])) {
                        s.add(xs[p], t[p]);
                        min = Math.min(min, t[p]);
                        max = Math.max(max, t[p]);
                    }
                }
                data.addSeries(s);
                XYSeriesRenderer one = new XYSeriesRenderer();
                one.setColor(0xc0000000 | COLORS[i % COLORS.length]);
                one.setLineWidth(1.5f);
                rr.addSeriesRenderer(one);
                kinds.add(LineChart.TYPE);
            }
        }
        if (!scatter) {
            rr.setXLabels(0);
            for (int p = 0; p < points; p++) {
                rr.addXTextLabel(xs[p], cats[p]);
            }
            rr.setXAxisMin(0.5);
            rr.setXAxisMax(points + 0.5);
        } else if (points > 0) {
            // room around the outer points, so a dot or bubble is not cut in half by the edge
            double lo = xs[0];
            double hi = xs[0];
            for (double x : xs) {
                lo = Math.min(lo, x);
                hi = Math.max(hi, x);
            }
            double pad = hi == lo ? 1 : (hi - lo) * 0.1;
            rr.setXAxisMin(lo - pad);
            rr.setXAxisMax(hi + pad);
        }
        rr.setYAxisMin(min);
        rr.setYAxisMax(max == min ? min + 1 : max + (max - min) * 0.08);
        if (combo) {
            rr.setYAxisMin(min2, 1);
            rr.setYAxisMax(max2 == min2 ? min2 + 1 : max2 + (max2 - min2) * 0.08, 1);
            rr.setYAxisAlign(com.codename1.ui.Component.RIGHT, 1);
            rr.setYLabelsAlign(com.codename1.ui.Component.LEFT, 1);
            rr.setYLabelsColor(1, ink);
        }
        style(rr, chart, ink, paper, text);
        if (combo) {
            int[] m = rr.getMargins();
            m[3] = (int) (text * 3);
            rr.setMargins(m);
        }
        rr.setXLabelsColor(ink);
        rr.setYLabelsColor(0, ink);
        rr.setYLabelsAlign(com.codename1.ui.Component.RIGHT);
        rr.setYLabelsPadding(text * 0.6f);
        rr.setMarginsColor(paper);
        rr.setShowGridY(true);
        rr.setGridColor(0x40000000 | (ink & 0xffffff));
        rr.setShowLegend(count > 1 || kinds.size() > count);
        if (type == SheetChart.BAR) {
            rr.setOrientation(XYMultipleSeriesRenderer.Orientation.VERTICAL);
        }
        rr.setBarSpacing(type == SheetChart.HISTOGRAM ? 0 : 0.4);
        String only = kinds.get(0);
        boolean mixed = false;
        for (String k : kinds) {
            mixed |= !k.equals(only);
        }
        if (mixed) {
            java.util.ArrayList<CombinedXYChart.XYCombinedChartDef> defs =
                    new java.util.ArrayList<CombinedXYChart.XYCombinedChartDef>();
            String[] order = {BarChart.TYPE, BubbleChart.TYPE, ScatterChart.TYPE, LineChart.TYPE};
            for (String k : order) {
                int n = 0;
                for (String each : kinds) {
                    n += each.equals(k) ? 1 : 0;
                }
                if (n == 0) {
                    continue;
                }
                int[] index = new int[n];
                n = 0;
                for (int i = 0; i < kinds.size(); i++) {
                    if (kinds.get(i).equals(k)) {
                        index[n++] = i;
                    }
                }
                defs.add(new CombinedXYChart.XYCombinedChartDef(k, index));
            }
            return new CombinedXYChart(data, rr, defs.toArray(new CombinedXYChart.XYCombinedChartDef[defs.size()]));
        }
        if (BarChart.TYPE.equals(only)) {
            return new BarChart(data, rr, grouping == SheetChart.STANDARD ? BarChart.Type.DEFAULT
                    : BarChart.Type.STACKED);
        }
        if (BubbleChart.TYPE.equals(only)) {
            return new BubbleChart(data, rr);
        }
        if (ScatterChart.TYPE.equals(only)) {
            return new ScatterChart(data, rr);
        }
        return new LineChart(data, rr);
    }

    // the chart a series of a chart of `type` is drawn with
    private static String seriesKind(int type, boolean secondary) {
        switch (type) {
            case SheetChart.COLUMN:
            case SheetChart.BAR:
            case SheetChart.HISTOGRAM:
                return BarChart.TYPE;
            case SheetChart.COMBO:
                return secondary ? LineChart.TYPE : BarChart.TYPE;
            case SheetChart.SCATTER:
                return ScatterChart.TYPE;
            case SheetChart.BUBBLE:
                return BubbleChart.TYPE;
            default:
                return LineChart.TYPE;
        }
    }

    private static String shortNumber(double v) {
        double r = Math.round(v * 100) / 100.0;
        return r == Math.floor(r) && Math.abs(r) < 1e15 ? String.valueOf((long) r) : String.valueOf(r);
    }

    private static void style(DefaultRenderer rr, SheetChart chart, int ink, int paper, float text) {
        rr.setChartTitle(chart.getTitle() == null ? "" : chart.getTitle());
        rr.setChartTitleTextSize(text * 1.3f);
        rr.setLabelsTextSize(text);
        rr.setLegendTextSize(text);
        rr.setLabelsColor(ink);
        rr.setAxesColor(0x80000000 | (ink & 0xffffff));
        // the grid fills the chart's own rectangle before painting it; the renderer's fill
        // covered more than that rectangle and blanked the rows below the chart
        rr.setBackgroundColor(paper);
        rr.setApplyBackgroundColor(false);
        rr.setPanEnabled(false);
        rr.setZoomEnabled(false);
        int top = chart.getTitle() == null ? (int) text : (int) (text * 2.6f);
        rr.setMargins(new int[] {top, (int) (text * 3), (int) (text * 2), (int) text});
    }

    private static boolean isText(Sheet s, int r, int c) {
        Object v = s.getCellValue(r, c);
        return v instanceof String && ((String) v).length() > 0;
    }

    private static boolean isNumber(Sheet s, int r, int c) {
        return s.getCellValue(r, c) instanceof Number;
    }

    private static double number(Sheet s, int r, int c) {
        Object v = s.getCellValue(r, c);
        return v instanceof Number ? ((Number) v).doubleValue() : 0;
    }

    private static String display(Sheet s, int r, int c) {
        Object v = s.getCellValue(r, c);
        return v == null ? "" : s.getCellText(r, c);
    }
}
