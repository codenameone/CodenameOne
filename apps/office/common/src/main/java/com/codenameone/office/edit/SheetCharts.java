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
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.ui.FontImage;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.List;

/// The chart commands of a sheet, and the charts' pictures: a `SheetChart` drawn with
/// `com.codename1.ui.chart.Chart`, through the shared `ChartSpec`, from the cells it names.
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
                this::chooseType).enabledWhen(cell, noCell));
        for (int i = 0; i < IDS.length; i++) {
            final int type = i;
            set.add(new OfficeCommand(IDS[i], "Insert", "Chart", TYPES[i] + " chart", ICONS[i], a -> insert(type))
                    .hide().enabledWhen(() -> grid.getSelectedChart() >= 0 || cell.test(), noCell));
        }
        set.add(new OfficeCommand("chart.edit", "Insert", "Chart", "Edit chart", FontImage.MATERIAL_EDIT,
                a -> edit()).enabledWhen(() -> grid.getSelectedChart() >= 0, "Tap a chart first"));
        addOptions(set);
    }

    // the chart options under the ids every editor uses for them: chart.type, chart.grouping,
    // chart.trendline, chart.dataLabels, chart.title and chart.legend
    private void addOptions(CommandSet set) {
        OfficeCommand.Check chosen = () -> selected() != null;
        String none = "Tap a chart first";
        set.add(new OfficeCommand("chart.type", "Insert", "Chart", "Change chart type",
                FontImage.MATERIAL_INSERT_CHART, this::chooseType).hide().enabledWhen(chosen, none)
                .arg("a type: " + join(TYPES), v -> {
                    int i = pick(TYPES, v);
                    return i < 0 ? "There is no such chart type" : change(c -> c.withType(i));
                }));
        final String[] groupings = {"Side by side", "Stacked", "Stacked to 100%"};
        set.add(new OfficeCommand("chart.grouping", "Insert", "Chart", "Grouping", FontImage.MATERIAL_STACKED_BAR_CHART,
                a -> choose(a, "Grouping", groupings, g -> change(c -> c.withGrouping(g)))).hide()
                .enabledWhen(chosen, none).arg("one of: " + join(groupings), v -> {
                    int i = pick(groupings, v);
                    return i < 0 ? "There is no such grouping" : change(c -> c.withGrouping(i));
                }));
        final String[] trends = {"None", "Linear", "Exponential", "Moving average"};
        set.add(new OfficeCommand("chart.trendline", "Insert", "Chart", "Trendline", FontImage.MATERIAL_TRENDING_UP,
                a -> choose(a, "Trendline", trends, t -> change(c -> c.withTrendline(t, c.getTrendPeriod())))).hide()
                .enabledWhen(chosen, none).arg("one of: " + join(trends), v -> {
                    int i = pick(trends, v);
                    return i < 0 ? "There is no such trendline" : change(c -> c.withTrendline(i, c.getTrendPeriod()));
                }));
        set.add(new OfficeCommand("chart.dataLabels", "Insert", "Chart", "Data labels", FontImage.MATERIAL_LABEL,
                a -> change(c -> c.withDataLabels(!c.isDataLabels()))).hide().enabledWhen(chosen, none)
                .arg("on or off", v -> onOff(v, true)));
        set.add(new OfficeCommand("chart.secondaryAxis", "Insert", "Chart", "Secondary axis",
                FontImage.MATERIAL_SHOW_CHART, a -> secondary(null)).hide().enabledWhen(chosen, none)
                .arg("on or off", this::secondary));
        set.add(new OfficeCommand("chart.legend", "Insert", "Chart", "Legend", FontImage.MATERIAL_LIST,
                a -> change(c -> c.withLegend(!c.isLegend()))).hide().enabledWhen(chosen, none)
                .arg("on or off", v -> onOff(v, false)));
        set.add(new OfficeCommand("chart.title", "Insert", "Chart", "Chart title", FontImage.MATERIAL_TITLE, a -> {
            SheetChart c = selected();
            String t = c == null ? null : Ask.value("Chart title", "Title", c.getTitle() == null ? "" : c.getTitle());
            if (t != null) {
                change(x -> x.withTitle(t));
            }
        }).hide().enabledWhen(chosen, none).arg("the title", v -> change(c -> c.withTitle(v))));
    }

    private interface Change {
        SheetChart apply(SheetChart c);
    }

    private interface Pick {
        void run(int index);
    }

    private SheetChart selected() {
        int i = grid.getSelectedChart();
        List<SheetChart> all = sheet().getCharts();
        return i < 0 || i >= all.size() ? null : all.get(i);
    }

    // applies `f` to the selected chart; null when it ran, otherwise why not
    private String change(Change f) {
        SheetChart c = selected();
        if (c == null) {
            return "Tap a chart first";
        }
        replace(grid.getSelectedChart(), f.apply(c));
        return null;
    }

    private String secondary(String v) {
        if (v == null) {
            return change(c -> c.withSecondaryAxis(!c.isSecondaryAxis()));
        }
        boolean on = "on".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) || "true".equalsIgnoreCase(v);
        if (!on && !"off".equalsIgnoreCase(v) && !"no".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
            return "Say on or off";
        }
        return change(c -> c.withSecondaryAxis(on));
    }

    private String onOff(String v, boolean labels) {
        boolean on = "on".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) || "true".equalsIgnoreCase(v);
        if (!on && !"off".equalsIgnoreCase(v) && !"no".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
            return "Say on or off";
        }
        return labels ? change(c -> c.withDataLabels(on)) : change(c -> c.withLegend(on));
    }

    private void choose(com.codename1.ui.Component anchor, String title, String[] labels, Pick p) {
        Runnable[] picks = new Runnable[labels.length];
        for (int i = 0; i < picks.length; i++) {
            final int k = i;
            picks[i] = () -> p.run(k);
        }
        Ask.choose(anchor == null ? grid : anchor, title, labels, -1, picks);
    }

    private static int pick(String[] labels, String v) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equalsIgnoreCase(t)
                    || (t.length() >= 3 && labels[i].regionMatches(true, 0, t, 0, t.length()))) {
                return i;
            }
        }
        return -1;
    }

    private static String join(String[] labels) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < labels.length; i++) {
            b.append(i == 0 ? "" : ", ").append(labels[i]);
        }
        return b.toString();
    }

    // opens from the button that asked: from the grid, which fills the window, the list had no
    // room above or below and sat on the bottom edge. With no button (a menu, the command
    // search) it is a dialog of its own.
    private void chooseType(com.codename1.ui.Component anchor) {
        Runnable[] picks = new Runnable[TYPES.length];
        for (int i = 0; i < picks.length; i++) {
            final int type = i;
            picks[i] = () -> insert(type);
        }
        Ask.choose(anchor, "Chart", TYPES, -1, picks);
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
        // a selection of several cells is what is charted, columns as well as rows; a single
        // cell charts the block of data around it
        int[] block = SheetData.selection(grid);
        if (block.length == 0 || block[0] == block[2] && block[1] == block[3]) {
            int column = SheetData.sheetColumn(grid, c);
            block = column < 0 ? new int[0] : region(r, column);
        }
        if (block.length == 0) {
            Ask.tell("Chart", "There is nothing to chart here. Select a cell in a block of numbers.");
            return;
        }
        SheetChart chart = new SheetChart(type, block[0], block[1], block[2], block[3]);
        // placed as Numbers places one: beside the data when a useful chart fits there on the
        // screen, under it otherwise, sized to what shows and scrolled into view
        int fitColumns = grid.getFittingColumns();
        int fitRows = grid.getFittingRows();
        int row = block[0];
        int column = block[3] + 2;
        int columns = Math.min(chart.getColumns(), fitColumns - column);
        if (columns < 4) {
            row = block[2] + 2;
            column = block[1];
            columns = Math.min(chart.getColumns(), Math.max(2, fitColumns - column));
        }
        int rows = Math.min(chart.getRows(), Math.max(6, fitRows - row - 1));
        chart = chart.withPlace(row, column, rows, columns);
        sheet().addChart(chart);
        grid.selectChart(sheet().getCharts().size() - 1);
        int top = SheetData.viewRow(grid, row);
        int bottom = SheetData.viewRow(grid, row + rows - 1);
        if (bottom >= 0) {
            grid.scrollToCell(bottom, column + columns - 1);
        }
        if (top >= 0) {
            grid.scrollToCell(top, column);
        }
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
            "Exponential trendline", "Moving average trendline", chart.isDataLabels() ? "Hide values" : "Show values",
            chart.isLegend() ? "Hide legend" : "Show legend"};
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
        actions[14] = () -> replace(index, chart.withLegend(!chart.isLegend()));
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
    static Chart picture(Sheet sheet, SheetChart chart, int ink, int paper) {
        Chart c = spec(sheet, chart).toChart();
        c.getAllStyles().setFgColor(ink);
        c.getAllStyles().setBgColor(paper);
        c.getAllStyles().setBgTransparency(0);
        return c;
    }

    /// The shared chart description of `chart` from the cells of `sheet` as they are now: the
    /// same `ChartSpec` Slides and Docs build their charts from.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `chart`: the chart
    ///
    /// #### Returns
    ///
    /// the spec
    static ChartSpec spec(Sheet sheet, SheetChart chart) {
        int r0 = chart.getFirstRow();
        int c0 = chart.getFirstColumn();
        int r1 = chart.getLastRow();
        int c1 = chart.getLastColumn();
        int type = chart.getType();
        boolean xy = type == SheetChart.SCATTER || type == SheetChart.BUBBLE;
        boolean bubble = type == SheetChart.BUBBLE;
        // a text top row names the series; a text left column labels the categories
        boolean header = r1 > r0 && isText(sheet, r0, c1) || r1 > r0 && isText(sheet, r0, c0) && c1 > c0
                && !isNumber(sheet, r0, c1);
        boolean labels = c1 > c0 && (isText(sheet, header ? r0 + 1 : r0, c0) || xy);
        int dataTop = header ? r0 + 1 : r0;
        int dataLeft = labels ? c0 + 1 : c0;
        int points = Math.max(0, r1 - dataTop + 1);
        // every column is a series; a bubble's sizes follow its values, a histogram has one
        int step = bubble ? 2 : 1;
        int lastSeries = type == SheetChart.HISTOGRAM || type == SheetChart.PIE ? dataLeft : c1;
        int count = Math.max(0, (lastSeries - dataLeft) / step + 1);
        String[] names = new String[count];
        double[][] values = new double[count][];
        double[][] sizes = bubble ? new double[count][] : null;
        String[] cats = new String[points];
        for (int r = dataTop; r <= r1; r++) {
            // the x of a scatter is its left column when that holds numbers, else the point's place
            cats[r - dataTop] = xy ? (labels && isNumber(sheet, r, c0) ? display(sheet, r, c0)
                    : String.valueOf(r - dataTop + 1)) : labels ? display(sheet, r, c0) : String.valueOf(r + 1);
        }
        for (int i = 0; i < count; i++) {
            int c = dataLeft + i * step;
            names[i] = header ? display(sheet, r0, c) : "Series " + (i + 1);
            values[i] = new double[points];
            if (sizes != null) {
                sizes[i] = new double[points];
            }
            for (int r = dataTop; r <= r1; r++) {
                values[i][r - dataTop] = number(sheet, r, c);
                if (sizes != null) {
                    sizes[i][r - dataTop] = c + 1 <= c1 ? number(sheet, r, c + 1) : 1;
                }
            }
        }
        return new ChartSpec(KINDS[Math.max(0, Math.min(KINDS.length - 1, type))])
                .setData(cats, names, values)
                .setBubbleSizes(sizes)
                .setTitle(chart.getTitle())
                .setGrouping(chart.getGrouping())
                .setTrendline(chart.getTrendline(), chart.getTrendPeriod())
                .setDataLabels(chart.isDataLabels())
                .setLegend(chart.isLegend())
                .setSecondaryAxis(chart.isSecondaryAxis());
    }

    // the shared kind of each SheetChart type, indexed by the type
    private static final String[] KINDS = {ChartElement.COLUMN, ChartElement.BAR, ChartElement.LINE,
        ChartElement.PIE, ChartElement.SCATTER, ChartElement.AREA, ChartElement.BUBBLE, ChartElement.RADAR,
        ChartElement.HISTOGRAM, ChartSpec.COMBO};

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
