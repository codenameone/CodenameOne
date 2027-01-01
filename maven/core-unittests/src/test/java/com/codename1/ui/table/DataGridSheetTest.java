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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    @FormTest
    void clearingAfterASortClearsOnlyTheRowsThatShowSelected() {
        DefaultTableModel m = new DefaultTableModel(new String[] {"A"},
                new Object[][] {{"A"}, {"D"}, {"C"}, {"B"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, 0, 1, 0);
        g.sortBy(g.getColumn(0), true);
        g.refreshLayout();
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertNull(m.getValueAt(1, 0));
        assertEquals("C", m.getValueAt(2, 0));
        assertEquals("B", m.getValueAt(3, 0));
    }

    @FormTest
    void aRowTheFilterDropsMidClearIsClearedWhole() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                return row.getValue(0) != null;
            }
        });
        g.refreshLayout();
        g.selectCells(1, 0, 1, 1);
        g.keyPressed(8);
        assertNull(m.getValueAt(1, 0));
        assertNull(m.getValueAt(1, 1));
        assertEquals("y", m.getValueAt(1, 2));
    }

    @FormTest
    void deleteReachesTheEditableCellsOfARangeThatEndsOnAReadOnlyOne() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.getColumn(1).setEditable(false);
        g.selectCells(0, 0, 0, 1);
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertEquals("a", m.getValueAt(0, 1));
    }

    @FormTest
    void everythingIsSelectedBeforeTheFirstLayoutToo() {
        DataGrid g = new DataGrid(numbers());
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        g.setWidth(400);
        g.setHeight(400);
        g.selectAll();
        assertEquals(0, g.getSelectedColumnRange()[0]);
        assertEquals(3, g.getSelectedColumnRange()[1]);
        assertEquals(4, g.getSelectedRowCount());
    }

    @FormTest
    void selectingAHiddenPartOfAMergeSelectsTheMerge() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{1, 1, 2, 2}});
        g.setSelectedCell(2, 2);
        assertEquals(1, g.getSelectedRow());
        assertEquals(1, g.getSelectedColumn());
    }

    @FormTest
    void aColumnHiddenUnderTheSelectionLeavesTheRangeInside() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, 3, 0, 0);
        g.getColumn(3).setVisible(false);
        g.refreshColumns();
        g.refreshLayout();
        assertEquals(2, g.getSelectedColumnRange()[1]);
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 2));
        assertEquals("1", m.getValueAt(0, 3), "a hidden column is not cleared");
    }

    @FormTest
    void aPageIsMeasuredByTheHeightsTheRowsHave() {
        Object[][] data = new Object[2000][1];
        for (int i = 0; i < data.length; i++) {
            data[i][0] = String.valueOf(i);
        }
        DataGrid g = show(new DefaultTableModel(new String[] {"A"}, data, true), DataGrid.SelectionMode.CELL_RANGE);
        g.setSelectedCell(0, 0);
        g.keyPressed(-34);
        int plain = g.getSelectedRow();
        assertTrue(plain > 3, "several rows fit: " + plain);
        for (int i = 0; i < data.length; i++) {
            g.setRowHeightMM(i, 30f);
        }
        g.refreshLayout();
        g.setSelectedCell(0, 0);
        g.keyPressed(-34);
        int tall = g.getSelectedRow();
        assertTrue(tall >= 1 && tall < plain, "fewer tall rows make a page: " + tall + " of " + plain);
        g.keyPressed(-33);
        assertEquals(0, g.getSelectedRow(), "and back");
    }

    @FormTest
    void tabOutOfTheLastCellLeavesTheGridWhileTyping() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.setSelectedCell(0, 3);
        Form form = Display.getInstance().getCurrent();
        g.keyPressed('7');
        g.keyReleased('7');
        assertTrue(g.isEditing());
        implementation.setDesktop(true);
        try {
            form.keyPressed(9);
        } finally {
            implementation.setDesktop(false);
        }
        assertEquals("7", m.getValueAt(0, 3), "what was typed is entered");
        assertSame(after, form.getFocused(), "and the one Tab leaves the grid");
    }

    @FormTest
    void aListenerThatCommitsWhenRowsMoveWritesToTheRowTyped() {
        final DefaultTableModel m = numbers();
        final DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.setSelectedCell(2, 1);
        g.keyPressed('7');
        g.keyReleased('7');
        assertTrue(g.isEditing());
        g.addSelectionListener(new com.codename1.ui.events.SelectionListener() {
            @Override
            public void selectionChanged(int oldSelected, int newSelected) {
                g.commitEdit();
            }
        });
        m.insertRow(0, "0", "new", "n", "0");
        assertEquals("b", m.getValueAt(2, 1), "the record that moved into the edited row's place");
        assertEquals("7", m.getValueAt(3, 1));
    }

    @FormTest
    void aCheckBoxFollowsZoomAndTheStylersAlignment() {
        DefaultTableModel m = new DefaultTableModel(new String[] {"On"}, new Object[][] {{Boolean.TRUE}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        final int[] box = new int[3];
        DefaultGridCellRenderer r = new DefaultGridCellRenderer() {
            @Override
            protected void paintCheck(com.codename1.ui.Graphics gr, GridCell cell, int x, int y, int size, boolean on) {
                box[0] = x;
                box[1] = y;
                box[2] = size;
            }
        };
        g.getColumn(0).setRenderer(r);
        g.setRowHeightMM(0, 20f);
        g.refreshLayout();
        Image out = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(out.getGraphics(), true);
        int size = box[2];
        int middle = box[1];
        int x = box[0];
        g.getColumn(0).setStyler(new GridCellStyler() {
            @Override
            public int getAlignment(DataGrid grid, int row, GridColumn c) {
                return com.codename1.ui.Component.LEFT;
            }

            @Override
            public int getTextStyle(DataGrid grid, int row, GridColumn c) {
                return 0;
            }

            @Override
            public int getTextColor(DataGrid grid, int row, GridColumn c) {
                return -1;
            }

            @Override
            public int getFillColor(DataGrid grid, int row, GridColumn c) {
                return -1;
            }

            @Override
            public int getVerticalAlignment(DataGrid grid, int row, GridColumn c) {
                return com.codename1.ui.Component.TOP;
            }
        });
        g.paintComponent(out.getGraphics(), true);
        assertTrue(box[1] < middle, "at the top");
        assertTrue(box[0] < x, "and at the left: " + box[0] + " was " + x);
        g.setZoom(2f);
        g.refreshLayout();
        g.paintComponent(out.getGraphics(), true);
        assertEquals(size * 2, box[2], 1);
    }

    @FormTest
    void anEmptyLineOfAWrappedCellIsKept() {
        DataGrid g = show(new DefaultTableModel(new String[] {"A"}, new Object[][] {{"a\n\nb"}}, true),
                DataGrid.SelectionMode.CELL_RANGE);
        assertEquals(3, DefaultGridCellRenderer.wrap("a\n\nb", com.codename1.ui.Font.getDefaultFont(), 500, 9).length);
        assertEquals(2, DefaultGridCellRenderer.wrap("a\nb", com.codename1.ui.Font.getDefaultFont(), 500, 9).length);
        assertNotNull(g);
    }

    @FormTest
    void aCellTheModelLocksMidClearKeepsItsValue() {
        final DefaultTableModel m = new DefaultTableModel(new String[]{"A", "B"},
                new Object[][]{{"open", "kept"}, {"x", "y"}}, true) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0 || getValueAt(row, 0) != null;
            }
        };
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, 0, 0, 1);
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertEquals("kept", m.getValueAt(0, 1));
    }

    @FormTest
    void aRowNamedUnderAMergeIsTheRowSelected() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.MULTIPLE_ROWS);
        g.setMergedCells(new int[][] {{1, 0, 3, 3}});
        g.setSelectedCell(2, 0);
        assertEquals(2, g.getSelectedRow());
        g.keyPressed(-35); // End
        assertEquals(2, g.getSelectedRow());
    }

    @FormTest
    void aRecordRemovedMidClearLeavesTheOthersAlone() {
        final DefaultTableModel m = new DefaultTableModel(new String[]{"A"},
                new Object[][]{{"a"}, {"b"}, {"c"}, {"not selected"}, {"nor this"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        m.addDataChangeListener(new com.codename1.ui.events.DataChangedListener() {
            @Override
            public void dataChanged(int row, int column) {
                if (row >= 0 && row < m.getRowCount() && m.getValueAt(row, 0) == null) {
                    m.removeRow(row);
                }
            }
        });
        g.selectCells(0, 0, 2, 0);
        g.keyPressed(8);
        assertEquals("not selected", m.getValueAt(m.getRowCount() - 2, 0));
        assertEquals("nor this", m.getValueAt(m.getRowCount() - 1, 0));
    }

    @FormTest
    void aPressOnAMergeSelectsTheRowUnderIt() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.MULTIPLE_ROWS);
        g.setMergedCells(new int[][] {{1, 0, 3, 0}});
        g.selectCells(2, 0, 3, 0);
        int[] b = new int[4];
        int[] one = new int[4];
        g.getCellBounds(2, 1, b);
        g.getCellBounds(1, 0, one);
        int x = one[0] + one[2] / 2;
        g.selectCellUnder(x, b[1] + b[3] / 2);
        assertArrayEquals(new int[] {2, 3}, g.getSelectedRows(), "it was in the selection");
        g.pointerPressed(g.getAbsoluteX() + x, g.getAbsoluteY() + b[1] + b[3] / 2);
        g.pointerReleased(g.getAbsoluteX() + x, g.getAbsoluteY() + b[1] + b[3] / 2);
        assertArrayEquals(new int[] {2}, g.getSelectedRows());
    }

    @FormTest
    void tabInANativeFieldGoesToTheNextCell() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.SINGLE_CELL);
        g.setSelectedCell(1, 0);
        assertTrue(g.editCellAt(1, 0));
        com.codename1.ui.TextField field = editorIn(g.getComponentForm().getFormLayeredPane(DataGrid.class, true));
        field.setText("77");
        Object tab = field.getClientProperty("cn1$tab");
        ((com.codename1.ui.events.ActionListener) tab).actionPerformed(
                new com.codename1.ui.events.ActionEvent(field, 1));
        assertEquals("77", String.valueOf(m.getValueAt(1, 0)));
        assertEquals(1, g.getSelectedRow());
        assertEquals(1, g.getSelectedColumn());
    }

    private static com.codename1.ui.TextField editorIn(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            com.codename1.ui.TextField f = k instanceof com.codename1.ui.TextField ? (com.codename1.ui.TextField) k
                    : k instanceof com.codename1.ui.Container ? editorIn((com.codename1.ui.Container) k) : null;
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    @FormTest
    void anEditUnderAMergeIsOfTheCellThatShows() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"A", "B"}, new Object[][]{
                {Boolean.TRUE, "a"}, {Boolean.FALSE, "b"}, {Boolean.FALSE, "c"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.MULTIPLE_ROWS);
        g.setMergedCells(new int[][] {{0, 0, 1, 0}, {0, 1, 1, 1}});
        int[] b = new int[4];
        g.getCellBounds(1, 0, b);
        int x = g.getAbsoluteX() + b[0] + b[2] / 2;
        int y = g.getAbsoluteY() + b[1] + b[3] / 2;
        g.pointerPressed(x, y);
        g.pointerReleased(x, y);
        assertEquals(1, g.getSelectedRow(), "the row pressed is the one selected");
        assertEquals(Boolean.FALSE, m.getValueAt(0, 0), "it showed true");
        assertEquals(Boolean.FALSE, m.getValueAt(1, 0));
        g.keyPressed(DataGrid.KEY_CODE_F2);
        assertEquals(Boolean.TRUE, m.getValueAt(0, 0));
        assertEquals(Boolean.FALSE, m.getValueAt(1, 0), "a row nobody sees changed");
        g.setSelectedCell(1, 1);
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 1));
        assertEquals("b", m.getValueAt(1, 1));
        g.keyPressed(DataGrid.KEY_CODE_F2);
        assertEquals(0, g.getEditingRow());
        g.cancelEdit();
    }

    @FormTest
    void aRangeWhoseKeyboardColumnIsHiddenIsStillCleared() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, 0, 0, 3);
        g.getColumn(3).setVisible(false);
        g.refreshColumns();
        g.refreshLayout();
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertNull(m.getValueAt(0, 2));
        assertEquals("1", m.getValueAt(0, 3), "a hidden column is not cleared");
    }

    @FormTest
    void tabGoesOnFromTheCellThatWasEdited() {
        DefaultTableModel m = numbers();
        DataGrid g = show(m, DataGrid.SelectionMode.SINGLE_CELL);
        g.setSelectedCell(0, 0);
        assertTrue(g.editCellAt(2, 0));
        com.codename1.ui.TextField field = editorIn(g.getComponentForm().getFormLayeredPane(DataGrid.class, true));
        field.setText("77");
        ((com.codename1.ui.events.ActionListener) field.getClientProperty("cn1$tab")).actionPerformed(
                new com.codename1.ui.events.ActionEvent(field, 1));
        assertEquals("77", String.valueOf(m.getValueAt(2, 0)));
        assertEquals(2, g.getSelectedRow());
        assertEquals(1, g.getSelectedColumn());
    }

    @FormTest
    void aMergeIsPaintedSelectedByAnyOfItsColumns() {
        DataGrid g = show(numbers(), DataGrid.SelectionMode.CELL_RANGE);
        final boolean[] selected = new boolean[1];
        g.getColumn(0).setRenderer(new DefaultGridCellRenderer() {
            @Override
            public void paint(com.codename1.ui.Graphics gr, GridCell cell, int x, int y, int w, int h) {
                if (cell.getRow() == 0) {
                    selected[0] = cell.shownSelected;
                }
            }
        });
        g.setMergedCells(new int[][] {{0, 0, 0, 2}});
        g.refreshLayout();
        g.selectCells(1, 1, 0, 3);
        Image out = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(out.getGraphics(), true);
        assertTrue(selected[0], "its text is drawn for a cell that is not selected");
        g.selectCells(1, 3, 0, 3);
        g.paintComponent(out.getGraphics(), true);
        assertFalse(selected[0]);
    }

    @FormTest
    void tabLeavesAGridWhoseLastRowWentWithTheEdit() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"A", "B"}, new Object[][]{{"keep", "b"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.SINGLE_CELL);
        g.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                return "keep".equals(m.getValueAt(0, 0));
            }
        });
        g.refreshLayout();
        g.setSelectedCell(0, 0);
        assertTrue(g.editCellAt(0, 0));
        com.codename1.ui.TextField field = editorIn(g.getComponentForm().getFormLayeredPane(DataGrid.class, true));
        field.setText("gone");
        implementation.setDesktop(true);
        try {
            ((com.codename1.ui.events.ActionListener) field.getClientProperty("cn1$tab")).actionPerformed(
                    new com.codename1.ui.events.ActionEvent(field, 1));
            flushSerialCalls();
            assertEquals("gone", m.getValueAt(0, 0));
            assertFalse(g.hasFocus(), "a second Tab was needed");
            assertTrue(after.hasFocus());
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void aClearStopsWhenAListenerShowsAnotherModel() {
        DefaultTableModel m = numbers();
        final DefaultTableModel other = numbers();
        final DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, 0, 1, 0);
        m.addDataChangeListener(new com.codename1.ui.events.DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                g.setModel(other);
            }
        });
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertEquals("4", other.getValueAt(0, 0));
        assertEquals("3", other.getValueAt(1, 0), "a cell nobody selected was cleared");
    }

    @FormTest
    void wrappedTextStaysInsideTheCellAtTheTop() {
        DefaultTableModel m = new DefaultTableModel(new String[] {"T"}, new Object[][] {{"one\ntwo\nthree"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.NONE);
        final int[] align = {com.codename1.ui.Component.TOP};
        g.getColumn(0).setStyler(new GridCellStyler() {
            @Override
            public int getAlignment(DataGrid grid, int row, GridColumn c) {
                return com.codename1.ui.Component.LEFT;
            }

            @Override
            public int getTextStyle(DataGrid grid, int row, GridColumn c) {
                return WRAP;
            }

            @Override
            public int getTextColor(DataGrid grid, int row, GridColumn c) {
                return -1;
            }

            @Override
            public int getFillColor(DataGrid grid, int row, GridColumn c) {
                return -1;
            }

            @Override
            public int getVerticalAlignment(DataGrid grid, int row, GridColumn c) {
                return align[0];
            }
        });
        final int[] bottom = new int[2];
        g.getColumn(0).setRenderer(new DefaultGridCellRenderer() {
            @Override
            public void paint(com.codename1.ui.Graphics gr, GridCell cell, int x, int y, int w, int h) {
                cell.getStyle().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
                cell.getStyle().setPadding(4, 4, 0, 0);
                int line = cell.getStyle().getFont().getHeight();
                implementation.setRecordDrawnStrings(true);
                super.paint(gr, cell, 0, 0, w, line * 2);
                bottom[0] = implementation.getDrawnStrings().size();
                implementation.setRecordDrawnStrings(false);
            }
        });
        g.refreshLayout();
        Image out = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(out.getGraphics(), true);
        assertEquals(1, bottom[0], "the second line was cut off by the bottom edge");
        align[0] = com.codename1.ui.Component.CENTER;
        g.paintComponent(out.getGraphics(), true);
        assertEquals(2, bottom[0], "centred, both show in full");
    }

    @FormTest
    void clearingUnderAMergeClearsTheCellThatShows() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"A"}, new Object[][]{{"visible"}, {"hidden"}, {"c"}}, true);
        DataGrid g = show(m, DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{0, 0, 1, 0}});
        g.selectCells(1, 0, 1, 0);
        g.keyPressed(8);
        assertNull(m.getValueAt(0, 0));
        assertEquals("hidden", m.getValueAt(1, 0), "what nobody saw was lost");
    }

    @FormTest
    void aStretchedColumnLeavesRoomForTheRowNumbers() {
        DataGrid g = show(new DefaultTableModel(new String[]{"A"}, new Object[][]{{"a"}}, true), DataGrid.SelectionMode.CELL_RANGE);
        g.getColumn(0).setFlex(1);
        g.setRowNumbersVisible(true);
        g.refreshLayout();
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        assertTrue(b[0] > 0, "after the numbers");
        assertEquals(g.getWidth(), b[0] + b[2]);
    }

    @FormTest
    void theEdgeAboveTheFirstScrolledRowIsTheFrozenOnes() throws Exception {
        Object[][] rows = new Object[200][1];
        DataGrid g = show(new DefaultTableModel(new String[]{"A"}, rows, true), DataGrid.SelectionMode.CELL_RANGE);
        g.setRowNumbersVisible(true);
        g.setFrozenRows(2);
        g.refreshLayout();
        java.lang.reflect.Method edge = DataGrid.class.getDeclaredMethod("rowEdgeAt", int.class, int.class);
        edge.setAccessible(true);
        int[] b = new int[4];
        g.getCellBounds(2, 0, b);
        int body = b[1];
        assertEquals(1, edge.invoke(g, 2, body + 1), "not scrolled");
        g.setSmoothScrolling(false);
        g.scrollToCell(199, 0);
        java.lang.reflect.Method at = DataGrid.class.getDeclaredMethod("rowAt", int.class);
        at.setAccessible(true);
        int first = (Integer) at.invoke(g, body + 1);
        assertTrue(first > 2, "it scrolled");
        assertEquals(1, edge.invoke(g, 2, body), "a row scrolled out of the view was taken");
        g.getCellBounds(first, 0, b);
        assertEquals(first, edge.invoke(g, 2, b[1] + b[3] + 1), "between two rows in the view");
        g.setFrozenRows(0);
        g.refreshLayout();
        g.getCellBounds(0, 0, b);
        int header = headerOf(g);
        assertEquals(-1, edge.invoke(g, 2, header), "the header's own edge");
    }

    private static int headerOf(DataGrid g) throws Exception {
        java.lang.reflect.Field h = DataGrid.class.getDeclaredField("headerH");
        h.setAccessible(true);
        return h.getInt(g);
    }

    @FormTest
    void aRowTallerThanTheViewStaysAtItsTop() {
        DataGrid g = show(new DefaultTableModel(new String[]{"A"}, new Object[50][1], true), DataGrid.SelectionMode.CELL_RANGE);
        g.setSmoothScrolling(false);
        g.setRowHeightMM(20, 50000);
        g.refreshLayout();
        g.scrollToCell(20, 0);
        int y = g.getOffsetY();
        assertTrue(y > 0);
        g.scrollToCell(20, 0);
        assertEquals(y, g.getOffsetY(), "it jumped to the row's other end");
    }

    @FormTest
    void theSelectionGoesWithAColumnThatIsDragged() throws Exception {
        assertArrayEquals(new int[] {3, 3}, afterMove(1, 1, 1, 3), "one cell");
        assertArrayEquals(new int[] {0, 0}, afterMove(1, 1, 0, 2), "another column went over it");
        assertArrayEquals(new int[] {1, 2}, afterMove(1, 2, 1, 2), "both ends change places");
        assertArrayEquals(new int[] {0, 3}, afterMove(0, 3, 1, 2), "inside the range");
        assertArrayEquals(new int[] {2, 2}, afterMove(1, 3, 1, 4), "the keyboard's, when they are apart");
        assertArrayEquals(new int[] {3, 3}, afterMove(1, 3, 0, 2), "a column from outside came between them");
    }

    // The columns selected once the column at `from` was dragged to `to`.
    private int[] afterMove(int first, int last, int from, int to) throws Exception {
        DataGrid g = show(new DefaultTableModel(new String[]{"A", "B", "C", "D", "E"}, new Object[3][5], true),
                DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(0, first, 1, last);
        set(g, "gesture", DataGrid.class.getDeclaredField("GESTURE_MOVE"));
        set(g, "dragColumn", from);
        set(g, "moveTarget", to);
        g.editEnded(true);
        g.refreshLayout();
        return g.getSelectedColumnRange();
    }

    private static void set(DataGrid g, String field, Object value) throws Exception {
        if (value instanceof java.lang.reflect.Field) {
            ((java.lang.reflect.Field) value).setAccessible(true);
            value = ((java.lang.reflect.Field) value).get(null);
        }
        java.lang.reflect.Field f = DataGrid.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(g, value);
    }
}
