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
package com.codename1.ui.table;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/// A cell range in a grid used as a sheet: what the keyboard, a clear, a merge and a zoom do.
class DataGridSheetTest extends UITestBase {
    private Button after;

    private static DefaultTableModel numbers() {
        return new DefaultTableModel(new String[]{"A", "B", "C", "D"}, new Object[][]{
                {"4", "a", "x", "1"}, {"3", "b", "y", "2"}, {"2", "c", "z", "3"}, {"1", "d", "w", "4"}}, true);
    }

    private DataGrid show(DefaultTableModel m, DataGrid.SelectionMode mode) {
        DataGrid g = new DataGrid(m);
        g.setSelectionMode(mode);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, g);
        after = new Button("After");
        form.add(BorderLayout.SOUTH, after);
        form.revalidate();
        g.refreshLayout();
        g.requestFocus();
        return g;
    }

    @FormTest
    void clearingASortedRangeClearsTheRecordsThatWereSelected() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.sortBy(g.getColumn(0), false);
        g.refreshLayout();
        // the records 4, 3 and 2: each one cleared goes to the end, and the rest move up
        g.selectCells(0, 0, 2, 0);
        g.keyPressed(8);
        assertEquals("1", m.getValueAt(3, 0), "the record that was not selected keeps its value");
        for (int r = 0; r < 3; r++) {
            assertNull(m.getValueAt(r, 0), "record " + r);
        }
    }

    @FormTest
    void aCellsStyleIsZoomedOnce() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.SINGLE_ROW);
        final int[] padding = new int[1];
        g.getColumn(0).setRenderer(new DefaultGridCellRenderer() {
            @Override
            public void paint(com.codename1.ui.Graphics gr, GridCell cell, int x, int y, int w, int h) {
                padding[0] = cell.getStyle().getPaddingLeftNoRTL();
            }
        });
        Image out = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(out.getGraphics(), true);
        int plain = padding[0];
        g.setZoom(2f);
        g.paintComponent(out.getGraphics(), true);
        assertEquals(plain * 2, padding[0], 1);
    }

    @FormTest
    void theColorOfACellOutsideTheRangeStays() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(1, 1, 1, 1);
        final StringBuilder shown = new StringBuilder();
        GridCellRenderer spy = new DefaultGridCellRenderer() {
            @Override
            public void paint(com.codename1.ui.Graphics gr, GridCell cell, int x, int y, int w, int h) {
                if (cell.getRow() == 1) {
                    shown.append(cell.shownSelected ? '1' : '0');
                }
            }
        };
        for (int i = 0; i < 4; i++) {
            g.getColumn(i).setRenderer(spy);
        }
        g.paintComponent(Image.createImage(g.getWidth(), g.getHeight(), 0).getGraphics(), true);
        assertEquals("0100", shown.toString());
    }

    @FormTest
    void theArrowsStepOverAMerge() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{1, 1, 2, 2}});
        g.setSelectedCell(1, 0);
        int right = Display.getInstance().getKeyCode(Display.GAME_RIGHT);
        int left = Display.getInstance().getKeyCode(Display.GAME_LEFT);
        int down = Display.getInstance().getKeyCode(Display.GAME_DOWN);
        g.keyPressed(right);
        assertEquals(1, g.getSelectedColumn(), "onto the merge");
        g.keyPressed(right);
        assertEquals(3, g.getSelectedColumn(), "and past all of it, not into a cell it hides");
        g.keyPressed(left);
        assertEquals(1, g.getSelectedColumn(), "back to the cell that shows");
        g.keyPressed(down);
        assertEquals(3, g.getSelectedRow(), "and down past its last row");
    }

    @FormTest
    void endStaysOnAMergeThatHoldsTheLastValue() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"A", "B", "C", "D"}, new Object[][]{
                {"1", "a", "hidden", null}, {"2", "hidden", null, null}, {null, null, null, null}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{0, 1, 1, 2}});
        g.setSelectedCell(0, 1);
        g.keyPressed(-35); // End
        assertEquals("0,1", g.getSelectedRow() + "," + g.getSelectedColumn());
    }

    @FormTest
    void everyRowUnderAMergeCanBeSelectedWhereRowsAre() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.SINGLE_ROW);
        g.setMergedCells(new int[][] {{1, 0, 3, 0}});
        g.setSelectedCell(0, 0);
        int down = Display.getInstance().getKeyCode(Display.GAME_DOWN);
        for (int row = 1; row < 4; row++) {
            g.keyPressed(down);
            assertEquals(row, g.getSelectedRow());
        }
    }

    @FormTest
    void aRightClickInsideSelectedRowsKeepsThem() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.MULTIPLE_ROWS);
        g.setContextMenuCommands(new Command("Delete"));
        g.selectCells(0, 0, 2, 0);
        int[] b = new int[4];
        g.getCellBounds(1, 2, b);
        g.selectCellUnder(b[0] + b[2] / 2, b[1] + b[3] / 2);
        assertArrayEquals(new int[] {0, 1, 2}, g.getSelectedRows());
        g.getCellBounds(3, 2, b);
        g.selectCellUnder(b[0] + b[2] / 2, b[1] + b[3] / 2);
        assertArrayEquals(new int[] {3}, g.getSelectedRows());
    }

    @FormTest
    void aCancelledRowDragLeavesTheRowAsItWas() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
        g.setRowNumbersVisible(true);
        g.setZoom(2f);
        g.refreshLayout();
        int[] first = new int[4];
        g.getCellBounds(0, 0, first);
        int x = first[0] / 2;
        int y = first[1] + first[3] - 1;
        assertEquals(true, g.editStarted(x, y, com.codename1.ui.ScrollSurface.EditTrigger.DRAG));
        g.editMoved(x, y + 30);
        g.editEnded(false);
        assertEquals(0f, g.getRowHeightMM(0), 0f);
        g.setRowHeightMM(0, 9f);
        g.refreshLayout();
        g.getCellBounds(0, 0, first);
        y = first[1] + first[3] - 1;
        g.editStarted(x, y, com.codename1.ui.ScrollSurface.EditTrigger.DRAG);
        g.editMoved(x, y + 30);
        g.editEnded(false);
        assertEquals(9f, g.getRowHeightMM(0), 0f);
    }

    @FormTest
    void tabGoesThroughARowsCellsAndThenLeavesTheGrid() {
        implementation.setDesktop(true);
        try {
            DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
            Form form = g.getComponentForm();
            g.setSelectedCell(0, 2);
            form.keyPressed(9);
            assertEquals(3, g.getSelectedColumn(), "the next cell");
            assertSame(g, form.getFocused());
            form.keyPressed(9);
            assertSame(after, form.getFocused(), "the row is done, so the keyboard moves on");
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void aTableDoesNotZoomUnlessAsked() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.SINGLE_ROW);
        assertFalse(g.zoomBy(2f, 1, 1));
        assertEquals(1f, g.getZoom(), 0f);
        g.setZoomGestures(true);
        g.zoomBy(2f, 1, 1);
        assertEquals(2f, g.getZoom(), 0.001f);
    }
}
