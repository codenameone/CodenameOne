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
    static final String[] TYPES = {"Column", "Bar", "Line", "Pie", "Scatter"};
    private static final String[] IDS = {"chart.column", "chart.bar", "chart.line", "chart.pie", "chart.scatter"};
    private static final char[] ICONS = {FontImage.MATERIAL_BAR_CHART, FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT,
        FontImage.MATERIAL_SHOW_CHART, FontImage.MATERIAL_PIE_CHART, FontImage.MATERIAL_SCATTER_PLOT};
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
        String[] labels = {"Title...", "Bigger", "Smaller", "Move right", "Move down", "Remove chart"};
        Runnable[] actions = new Runnable[labels.length];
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
        // a text top row names the series; a text left column labels the categories
        boolean header = r1 > r0 && isText(sheet, r0, c1) || r1 > r0 && isText(sheet, r0, c0) && c1 > c0
                && !isNumber(sheet, r0, c1);
        boolean labels = c1 > c0 && (isText(sheet, header ? r0 + 1 : r0, c0) || chart.getType() == SheetChart.SCATTER);
        int dataTop = header ? r0 + 1 : r0;
        int dataLeft = labels ? c0 + 1 : c0;
        float text = Math.max(10, com.codename1.ui.CN.convertToPixels(2.2f));
        AbstractChart view;
        if (chart.getType() == SheetChart.PIE) {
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
            view = new PieChart(s, rr);
        } else {
            XYMultipleSeriesDataset data = new XYMultipleSeriesDataset();
            XYMultipleSeriesRenderer rr = new XYMultipleSeriesRenderer();
            boolean scatter = chart.getType() == SheetChart.SCATTER;
            double min = 0;
            double max = 0;
            for (int c = dataLeft; c <= c1; c++) {
                XYSeries s = new XYSeries(header ? display(sheet, r0, c) : "Series " + (c - dataLeft + 1));
                for (int r = dataTop; r <= r1; r++) {
                    double y = number(sheet, r, c);
                    double x = scatter && labels ? number(sheet, r, c0) : r - dataTop + 1;
                    s.add(x, y);
                    min = Math.min(min, y);
                    max = Math.max(max, y);
                }
                data.addSeries(s);
                XYSeriesRenderer one = new XYSeriesRenderer();
                one.setColor(0xff000000 | COLORS[(c - dataLeft) % COLORS.length]);
                if (chart.getType() == SheetChart.LINE) {
                    one.setLineWidth(3);
                    one.setPointStyle(PointStyle.CIRCLE);
                    one.setFillPoints(true);
                } else if (scatter) {
                    one.setPointStyle(PointStyle.CIRCLE);
                    one.setFillPoints(true);
                }
                rr.addSeriesRenderer(one);
            }
            if (!scatter) {
                rr.setXLabels(0);
                for (int r = dataTop; r <= r1; r++) {
                    rr.addXTextLabel(r - dataTop + 1, labels ? display(sheet, r, c0) : String.valueOf(r + 1));
                }
                rr.setXAxisMin(0.5);
                rr.setXAxisMax(r1 - dataTop + 1.5);
            }
            rr.setYAxisMin(min);
            rr.setYAxisMax(max == min ? min + 1 : max + (max - min) * 0.08);
            style(rr, chart, ink, paper, text);
            rr.setXLabelsColor(ink);
            rr.setYLabelsColor(0, ink);
            rr.setYLabelsAlign(com.codename1.ui.Component.RIGHT);
            rr.setYLabelsPadding(text * 0.6f);
            rr.setMarginsColor(paper);
            rr.setShowGridY(true);
            rr.setGridColor(0x40000000 | (ink & 0xffffff));
            rr.setShowLegend(c1 > dataLeft);
            if (chart.getType() == SheetChart.BAR) {
                rr.setOrientation(XYMultipleSeriesRenderer.Orientation.VERTICAL);
            }
            if (chart.getType() == SheetChart.COLUMN || chart.getType() == SheetChart.BAR) {
                rr.setBarSpacing(0.4);
                view = new BarChart(data, rr, BarChart.Type.DEFAULT);
            } else if (scatter) {
                view = new ScatterChart(data, rr);
            } else {
                view = new LineChart(data, rr);
            }
        }
        ChartComponent cc = new ChartComponent(view);
        cc.getAllStyles().setBgTransparency(0);
        return cc;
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
