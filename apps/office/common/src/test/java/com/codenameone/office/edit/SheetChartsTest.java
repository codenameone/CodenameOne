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

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The chart commands: a chart of the data around the cell, drawn over the grid, selected by
/// a tap, retyped, edited and removed, each undoable.
@CodenameOneTest
public class SheetChartsTest {
    private int choice = -1;

    @AfterEach
    public void reset() {
        // an answerer left installed answers every later test's dialogs in this JVM
        Ask.setAnswers(null);
    }

    @Test
    public void insertSelectRetypeAndRemove() throws Throwable {
        DocCommandsTest.onEdt(this::run);
    }

    private void run() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "Spend";
            }

            @Override
            public int choice(String title, String[] labels) {
                return choice;
            }

            @Override
            public void told(String title, String text) {
            }
        });
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        ChartGrid grid = (ChartGrid) ed.getGrid();
        Object[][] data = {{"Month", "Sales", "Cost"}, {"Jan", 4d, 2d}, {"Feb", 7d, 3d}, {"Mar", 5d, 4d}};
        for (int r = 0; r < data.length; r++) {
            for (int c = 0; c < 3; c++) {
                sheet.setCellValue(r, c, data[r][c]);
            }
        }
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        f.revalidate();
        tap(grid, 2, 1);
        set.run("chart.column", null);
        List<SheetChart> charts = sheet.getCharts();
        assertEquals(1, charts.size());
        SheetChart c = charts.get(0);
        assertEquals("0,0 3,2", c.getFirstRow() + "," + c.getFirstColumn() + " " + c.getLastRow() + ","
                + c.getLastColumn(), "the block of data around the cell");
        assertEquals(0, grid.getSelectedChart(), "a new chart is selected");

        // drawn over the grid without a failure, and something of it reaches the pixels
        Image img = Image.createImage(Math.max(400, grid.getWidth()), Math.max(400, grid.getHeight()), 0xffffffff);
        grid.paintComponent(img.getGraphics(), true);
        int[] b = new int[4];
        assertTrue(grid.getChartBounds(c, b));
        assertTrue(b[2] > 0 && b[3] > 0);

        // a tap elsewhere deselects; a tap on the chart selects it
        tap(grid, 1, 0);
        assertEquals(-1, grid.getSelectedChart());
        grid.pointerPressed(grid.getAbsoluteX() + b[0] + b[2] / 2, grid.getAbsoluteY() + b[1] + b[3] / 2);
        grid.pointerReleased(grid.getAbsoluteX() + b[0] + b[2] / 2, grid.getAbsoluteY() + b[1] + b[3] / 2);
        assertEquals(0, grid.getSelectedChart());

        set.run("chart.pie", null);
        assertEquals(SheetChart.PIE, sheet.getCharts().get(0).getType(), "the selected chart is retyped");
        choice = 0;
        set.run("chart.edit", null);
        assertEquals("Spend", sheet.getCharts().get(0).getTitle());
        grid.paintComponent(img.getGraphics(), true);
        choice = 5;
        set.run("chart.edit", null);
        assertTrue(sheet.getCharts().isEmpty(), "removed");
        ed.undo();
        assertEquals("Spend", sheet.getCharts().get(0).getTitle(), "undo puts it back");

        // every kind draws, and the menu sets the stacking, the trendline and the values
        grid.selectChart(0);
        for (int type = SheetChart.COLUMN; type <= SheetChart.COMBO; type++) {
            set.run("chart." + TYPE_IDS[type], null);
            assertEquals(type, sheet.getCharts().get(0).getType());
            grid.paintComponent(img.getGraphics(), true);
            snapshot(sheet, sheet.getCharts().get(0), TYPE_IDS[type]);
        }
        set.run("chart.area", null);
        choice = 7;
        set.run("chart.edit", null);
        assertEquals(SheetChart.STACKED, sheet.getCharts().get(0).getGrouping());
        choice = 11;
        set.run("chart.edit", null);
        assertEquals(SheetChart.TREND_EXPONENTIAL, sheet.getCharts().get(0).getTrendline());
        choice = 13;
        set.run("chart.edit", null);
        assertTrue(sheet.getCharts().get(0).isDataLabels());
        grid.paintComponent(img.getGraphics(), true);

        // as an agent runs it: one value picks the menu entry and then answers its question
        com.codenameone.office.commands.ScriptedAnswers agent =
                new com.codenameone.office.commands.ScriptedAnswers("title...=Q1 sales");
        Ask.setAnswers(agent);
        grid.selectChart(0);
        set.run("chart.edit", "title...=Q1 sales");
        assertEquals("Q1 sales", sheet.getCharts().get(0).getTitle());
        assertEquals("", agent.getSaid(), "nothing was left unanswered");

        // the option ids every editor shares, given their values in words
        assertNull(set.run("chart.grouping", "stacked"));
        assertEquals(SheetChart.STACKED, sheet.getCharts().get(0).getGrouping());
        assertNull(set.run("chart.trendline", "linear"));
        assertEquals(SheetChart.TREND_LINEAR, sheet.getCharts().get(0).getTrendline());
        assertNull(set.run("chart.legend", "off"));
        assertFalse(sheet.getCharts().get(0).isLegend());
        assertNull(set.run("chart.dataLabels", "off"));
        assertFalse(sheet.getCharts().get(0).isDataLabels());
        assertNull(set.run("chart.title", "Q2"));
        assertEquals("Q2", sheet.getCharts().get(0).getTitle());
        assertNull(set.run("chart.type", "line"));
        assertEquals(SheetChart.LINE, sheet.getCharts().get(0).getType());
        assertNotNull(set.run("chart.type", "donut"));

        // a row inserted above moves the chart with its data
        sheet.insertRows(0, 1);
        assertEquals(1, sheet.getCharts().get(0).getFirstRow());
        Display.getInstance().callSerially(() -> { });
    }

    private PartEditors.SheetEditor monthly(Form f) {
        PartEditors.SheetEditor ed;
        try {
            ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        Sheet sheet = ed.getWorkbook().getSheet(0);
        Object[][] data = {{"Month", "Sales", "Cost"}, {"Jan", 4d, 2d}, {"Feb", 7d, 3d}, {"Mar", 5d, 4d}};
        for (int r = 0; r < data.length; r++) {
            for (int c = 0; c < 3; c++) {
                sheet.setCellValue(r, c, data[r][c]);
            }
        }
        f.add(BorderLayout.CENTER, ed.getComponent());
        return ed;
    }

    // A chart of A1:B4 plotted column C as well: the selection gave the chart its rows, and
    // the columns came from the whole block of data around the cell.
    @Test
    public void aChartOfASelectionChartsOnlyItsColumns() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Form f = new Form("sheet", new BorderLayout());
            PartEditors.SheetEditor ed = monthly(f);
            ToolStrips s = new ToolStrips(ed);
            s.build(ed::undo, ed::redo, k -> { });
            f.show();
            f.revalidate();
            ed.getGrid().selectCells(0, 0, 3, 1);
            s.getCommands().run("chart.column", null);
            List<SheetChart> charts = ed.getWorkbook().getSheet(0).getCharts();
            assertEquals(1, charts.size());
            SheetChart c = charts.get(0);
            assertEquals("0,0 3,1", c.getFirstRow() + "," + c.getFirstColumn() + " " + c.getLastRow() + ","
                    + c.getLastColumn(), "A1:B4, not column C");
        });
    }

    // Chart... from the toolbar opened its list of types from the grid, which fills the
    // window: no room above it or below it, the list sat on the bottom edge and two of the
    // ten types showed. It opens from the button that asked.
    @Test
    public void theChartTypesOpenFromTheButtonAndAllShow() throws Throwable {
        final Form f = new Form("sheet", new BorderLayout());
        final PartEditors.SheetEditor[] ed = new PartEditors.SheetEditor[1];
        final com.codename1.ui.Button[] chart = new com.codename1.ui.Button[1];
        final CommandSet[] set = new CommandSet[1];
        com.codenameone.office.UserInput.onEdt(() -> {
            ed[0] = monthly(f);
            ToolStrips s = new ToolStrips(ed[0]);
            s.build(ed[0]::undo, ed[0]::redo, k -> { });
            set[0] = s.getCommands();
            chart[0] = new com.codename1.ui.Button("Chart");
            f.add(BorderLayout.NORTH, chart[0]);
            f.show();
            f.revalidate();
            ed[0].getGrid().setSelectedCell(2, 1);
        });
        com.codenameone.office.UserInput.settle();
        try {
            com.codenameone.office.UserInput.onEdt(() -> com.codename1.ui.CN.callSerially(
                    () -> set[0].get("chart.insert").run(chart[0])));
            com.codenameone.office.UserInput.settle();
            com.codenameone.office.UserInput.onEdt(() -> {
                assertTrue(com.codename1.ui.CN.getCurrentForm() instanceof com.codename1.ui.Dialog, "the types show");
                int h = Display.getInstance().getDisplayHeight();
                int w = Display.getInstance().getDisplayWidth();
                List<String> out = new java.util.ArrayList<String>();
                for (String type : SheetCharts.TYPES) {
                    com.codename1.ui.Component b = find(com.codename1.ui.CN.getCurrentForm(), type);
                    assertNotNull(b, type + " is in the list");
                    if (b.getAbsoluteY() < 0 || b.getAbsoluteY() + b.getHeight() > h || b.getAbsoluteX() < 0
                            || b.getAbsoluteX() + b.getWidth() > w || b.getHeight() <= 0
                            || b.getAbsoluteY() + b.getHeight() > visibleBottom(b)) {
                        out.add(type + "@" + b.getAbsoluteY() + "+" + b.getHeight());
                    }
                }
                assertTrue(out.isEmpty(), "every type shows in a " + w + "x" + h + " window: " + out);
            });
        } finally {
            com.codenameone.office.UserInput.onEdt(() -> {
                if (com.codename1.ui.CN.getCurrentForm() instanceof com.codename1.ui.Dialog) {
                    ((com.codename1.ui.Dialog) com.codename1.ui.CN.getCurrentForm()).dispose();
                }
            });
            com.codenameone.office.UserInput.settle();
        }
    }

    // the bottom of what a scrolling parent shows of `c`
    private static int visibleBottom(com.codename1.ui.Component c) {
        int bottom = Integer.MAX_VALUE;
        for (com.codename1.ui.Container p = c.getParent(); p != null; p = p.getParent()) {
            if (p.isScrollableY()) {
                bottom = Math.min(bottom, p.getAbsoluteY() + p.getHeight());
            }
        }
        return bottom;
    }

    private static com.codename1.ui.Component find(com.codename1.ui.Container c, String text) {
        for (com.codename1.ui.Component k : c) {
            if (k instanceof com.codename1.ui.Label && text.equals(((com.codename1.ui.Label) k).getText())) {
                return k;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component in = find((com.codename1.ui.Container) k, text);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    private static final String[] TYPE_IDS = {"column", "bar", "line", "pie", "scatter", "area", "bubble", "radar",
        "histogram", "combo"};

    @Test
    public void stackingTrendsAndBins() {
        double[][] v = {{1, 2}, {3, -2}};
        double[][] st = SheetCharts.stack(v, SheetChart.STACKED);
        assertEquals(4, st[1][0], 1e-9);
        assertEquals(0, st[1][1], 1e-9);
        double[][] pc = SheetCharts.stack(v, SheetChart.PERCENT_STACKED);
        assertEquals(25, pc[0][0], 1e-9);
        assertEquals(100, pc[1][0], 1e-9);
        double[] x = {1, 2, 3, 4};
        double[] lin = SheetCharts.trend(x, new double[] {3, 5, 7, 9}, SheetChart.TREND_LINEAR, 2);
        assertEquals(11, lin[3] + 2, 1e-9);
        double[] ex = SheetCharts.trend(x, new double[] {2, 4, 8, 16}, SheetChart.TREND_EXPONENTIAL, 2);
        assertEquals(16, ex[3], 1e-6);
        assertEquals(0, SheetCharts.trend(x, new double[] {2, 0, 8, 16}, SheetChart.TREND_EXPONENTIAL, 2).length);
        double[] ma = SheetCharts.trend(x, new double[] {2, 4, 6, 8}, SheetChart.TREND_MOVING_AVERAGE, 3);
        assertTrue(Double.isNaN(ma[1]));
        assertEquals(6, ma[3], 1e-9);
        double[][] b = SheetCharts.bins(new double[] {1, 2, 2, 3, 9, 10, 10, 10, 10});
        assertEquals(3, b[0].length);
        assertEquals(4, b[1][0], 1e-9);
        assertEquals(5, b[1][2], 1e-9);
    }

    // with -Djourney.out, each kind drawn alone into a picture to look at
    private static void snapshot(Sheet sheet, SheetChart chart, String name) throws java.io.IOException {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        com.codename1.ui.chart.Chart cc = SheetCharts.picture(sheet, chart, 0x202020, 0xffffff);
        cc.setWidth(480);
        cc.setHeight(320);
        Image pic = Image.createImage(480, 320, 0xffffffff);
        cc.paint(pic.getGraphics());
        try (java.io.OutputStream out = new java.io.FileOutputStream(dir + "/chart-" + name + ".png")) {
            com.codename1.ui.util.ImageIO.getImageIO().save(pic, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
        }
    }

    private static void tap(ChartGrid grid, int viewRow, int column) {
        int[] b = new int[4];
        grid.getCellBounds(viewRow, column, b);
        int x = grid.getAbsoluteX() + b[0] + b[2] / 2;
        int y = grid.getAbsoluteY() + b[1] + b[3] / 2;
        grid.pointerPressed(x, y);
        grid.pointerReleased(x, y);
    }
}
