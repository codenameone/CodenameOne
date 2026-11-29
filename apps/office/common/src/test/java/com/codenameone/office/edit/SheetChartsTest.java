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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The chart commands: a chart of the data around the cell, drawn over the grid, selected by
/// a tap, retyped, edited and removed, each undoable.
@CodenameOneTest
public class SheetChartsTest {
    private int choice = -1;

    @AfterEach
    public void reset() {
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

        // as an agent runs it: one value picks the menu entry and then answers its question
        com.codenameone.office.commands.ScriptedAnswers agent =
                new com.codenameone.office.commands.ScriptedAnswers("title...=Q1 sales");
        Ask.setAnswers(agent);
        grid.selectChart(0);
        set.run("chart.edit", "title...=Q1 sales");
        assertEquals("Q1 sales", sheet.getCharts().get(0).getTitle());
        assertEquals("", agent.getSaid(), "nothing was left unanswered");

        // a row inserted above moves the chart with its data
        sheet.insertRows(0, 1);
        assertEquals(1, sheet.getCharts().get(0).getFirstRow());
        Display.getInstance().callSerially(() -> { });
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
