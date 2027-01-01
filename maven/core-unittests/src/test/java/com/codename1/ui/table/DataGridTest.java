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
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.accessibility.AccessibilityNode;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.events.SelectionListener;
import com.codename1.ui.layouts.BorderLayout;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The grid through its surface: what a tap, a drag and a key do, what a
/// paint reads, and how an edit reaches the model.
class DataGridTest extends UITestBase {

    private DataGrid show(DataGrid g) {
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, g);
        form.revalidate();
        g.refreshLayout();
        return g;
    }

    private static DefaultTableModel people() {
        return new DefaultTableModel(new String[]{"Name", "Team", "Score", "Active"}, new Object[][]{
                {"dana", "red", Integer.valueOf(7), Boolean.TRUE},
                {"Ann", "blue", Integer.valueOf(3), Boolean.FALSE},
                {"carl", "red", Integer.valueOf(3), Boolean.TRUE},
                {"Bea", "blue", Integer.valueOf(9), Boolean.FALSE},
        }, true);
    }

    // The middle of a cell, in the grid's coordinates.
    private static int[] at(DataGrid g, int row, int column) {
        int[] b = new int[4];
        g.getCellBounds(row, column, b);
        return new int[]{b[0] + b[2] / 2, b[1] + b[3] / 2};
    }

    private static int[] header(DataGrid g, int column) {
        int[] b = new int[4];
        g.getCellBounds(0, column, b);
        return new int[]{b[0] + b[2] / 2, g.getHeaderHeight() / 2};
    }

    private static long tapClock;

    private static void tap(DataGrid g, int[] p) {
        // Taps of a test follow each other in microseconds; spread them so
        // two in a row are not taken for a double tap.
        long now = System.currentTimeMillis();
        while (now - tapClock < 400) {
            Thread.yield();
            now = System.currentTimeMillis();
        }
        g.pointerPressed(g.getAbsoluteX() + p[0], g.getAbsoluteY() + p[1]);
        g.pointerReleased(g.getAbsoluteX() + p[0], g.getAbsoluteY() + p[1]);
        tapClock = System.currentTimeMillis();
    }

    private static void doubleTap(DataGrid g, int[] p) {
        long now = System.currentTimeMillis();
        while (now - tapClock < 400) {
            Thread.yield();
            now = System.currentTimeMillis();
        }
        for (int i = 0; i < 2; i++) {
            g.pointerPressed(g.getAbsoluteX() + p[0], g.getAbsoluteY() + p[1]);
            g.pointerReleased(g.getAbsoluteX() + p[0], g.getAbsoluteY() + p[1]);
        }
        tapClock = System.currentTimeMillis();
    }

    private static void drag(DataGrid g, int fx, int fy, int tx, int ty) {
        int ax = g.getAbsoluteX();
        int ay = g.getAbsoluteY();
        g.pointerPressed(ax + fx, ay + fy);
        g.pointerDragged(ax + (fx + tx) / 2, ay + (fy + ty) / 2);
        g.pointerDragged(ax + tx, ay + ty);
        g.pointerReleased(ax + tx, ay + ty);
    }

    @FormTest
    void longTextRunsOverEmptyCellsOnlyWhenAsked() {
        String text = "a long piece of text that is much wider than its cell";
        text = text + text + text + text;
        DataGrid g = show(new DataGrid(new DefaultTableModel(new String[]{"A", "B", "C", "D"}, new Object[][]{
                {text, "", "", ""},
                {text, "full", "", ""},
                {Integer.valueOf(12345678), "", "", ""},
        }, true)));
        for (GridColumn c : g.getColumns()) {
            c.setWidthMM(8);
        }
        final int[] widths = new int[3];
        g.setDefaultRenderer(new DefaultGridCellRenderer() {
            @Override
            public void paint(Graphics gr, GridCell cell, int x, int y, int width, int height) {
                if (cell.getColumn() == cell.getGrid().getColumn(0) && cell.getRow() < widths.length) {
                    widths[cell.getRow()] = width;
                }
                super.paint(gr, cell, x, y, width, height);
            }
        });
        g.refreshLayout();
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        int own = b[2];
        int all = own;
        for (int i = 1; i < 4; i++) {
            g.getCellBounds(0, i, b);
            all += b[2];
        }
        assertFalse(g.isTextOverflow());
        paint(g);
        assertEquals(own, widths[0], "text overflowed although it was not asked to");
        g.setTextOverflow(true);
        assertTrue(g.isTextOverflow());
        paint(g);
        assertEquals(all, widths[0], "the text did not run over the empty cells beside it");
        assertEquals(own, widths[1], "text ran over a cell that is not empty");
        assertEquals(own, widths[2], "a number ran over its neighbours");

        // centred text keeps to its cell rather than centring over the run
        g.getColumn(0).setAlignment(Component.CENTER);
        paint(g);
        assertEquals(own, widths[0], "centred text ran over its neighbours");
        g.getColumn(0).setAlignment(-1);

        // the cell's fill stays its own: only the text spans
        g.getColumn(0).setStyler(new GridCellStyler() {
            public int getTextStyle(DataGrid grid, int row, GridColumn column) {
                return 0;
            }

            public int getTextColor(DataGrid grid, int row, GridColumn column) {
                return -1;
            }

            public int getFillColor(DataGrid grid, int row, GridColumn column) {
                return row == 0 ? 0xff0000 : -1;
            }

            public int getAlignment(DataGrid grid, int row, GridColumn column) {
                return -1;
            }

            public int getVerticalAlignment(DataGrid grid, int row, GridColumn column) {
                return -1;
            }
        });
        g.clearSelection();
        Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
        Graphics gr = img.getGraphics();
        gr.translate(-g.getX(), -g.getY());
        g.paintComponent(gr, true);
        assertEquals(own, widths[0], "a filled cell's text ran off its fill");
        int[] rgb = img.getRGB();
        // find the filled cell's row in the picture, then look beside it
        int w = img.getWidth();
        int redY = -1;
        for (int y = 0; y < img.getHeight() && redY < 0; y++) {
            if ((rgb[y * w + 2] & 0xffffff) == 0xff0000) {
                redY = y;
            }
        }
        assertTrue(redY >= 0, "the cell's own fill was not painted");
        g.getCellBounds(0, 1, b);
        assertTrue((rgb[(redY + 2) * w + b[0] + b[2] / 2] & 0xffffff) != 0xff0000,
                "the fill ran over the neighbouring cell");
    }

    /// A selected cell keeps its own fill: the selection is a translucent wash of the accent
    /// and an accent border over it, and the text picks a colour that reads against both,
    /// for a light fill and for a dark one (as a dark theme or inverted editing gives).
    @FormTest
    void selectedFilledCellKeepsItsFillUnderTheAccent() {
        int[] fills = {0xfff2a0, 0x1e2a3a};
        for (int f = 0; f < fills.length; f++) {
            final int fill = fills[f];
            DataGrid g = show(new DataGrid(people()));
            g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
            g.getColumn(0).setStyler(new GridCellStyler() {
                public int getTextStyle(DataGrid grid, int row, GridColumn column) {
                    return 0;
                }

                public int getTextColor(DataGrid grid, int row, GridColumn column) {
                    return -1;
                }

                public int getFillColor(DataGrid grid, int row, GridColumn column) {
                    return fill;
                }

                public int getAlignment(DataGrid grid, int row, GridColumn column) {
                    return -1;
                }

                public int getVerticalAlignment(DataGrid grid, int row, GridColumn column) {
                    return -1;
                }
            });
            g.selectCells(0, 0, 0, 0);
            Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
            Graphics gr = img.getGraphics();
            gr.translate(-g.getX(), -g.getY());
            g.paintComponent(gr, true);
            int[] rgb = img.getRGB();
            int w = img.getWidth();
            int[] b = new int[4];
            g.getCellBounds(0, 0, b);
            int x0 = b[0];
            int accent = GridLook.selected("DataGridRow").getBgColor() & 0xffffff;
            // the picture's rows sit under the column headers: find the cell by its top border
            int y0 = -1;
            for (int y = 0; y < img.getHeight() && y0 < 0; y++) {
                if ((rgb[y * w + x0 + b[2] / 2] & 0xffffff) == accent) {
                    y0 = y;
                }
            }
            assertTrue(y0 >= 0, "no accent border over the selected filled cell");
            int expected = GridLook.mix(fill, accent, DataGrid.SELECTED_FILL_TINT);
            // a pixel inside the cell, clear of the border and the text (left padding)
            int inside = rgb[(y0 + 3) * w + x0 + 2] & 0xffffff;
            assertTrue(near(inside, expected, 24), "the wash over the fill is " + Integer.toHexString(inside)
                    + ", expected about " + Integer.toHexString(expected));
            assertTrue(!near(inside, accent, 8) || near(fill, accent, 8), "the selection hid the fill");
            int border = rgb[y0 * w + x0 + b[2] / 2] & 0xffffff;
            assertEquals(Integer.toHexString(accent), Integer.toHexString(border), "no accent border over the fill");
            // the text colour picked for the cell contrasts with the washed fill
            int text = DefaultGridCellRenderer.textOverSelectedFill(fill);
            int contrast = Math.abs(luma(text) - luma(expected));
            assertTrue(contrast > 90, "the selected filled cell's text is unreadable: contrast " + contrast);
        }
    }

    private static boolean near(int a, int b, int tol) {
        return Math.abs(((a >> 16) & 0xff) - ((b >> 16) & 0xff)) <= tol
                && Math.abs(((a >> 8) & 0xff) - ((b >> 8) & 0xff)) <= tol
                && Math.abs((a & 0xff) - (b & 0xff)) <= tol;
    }

    private static int luma(int rgb) {
        return (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587 + (rgb & 0xff) * 114) / 1000;
    }

    private static void paint(DataGrid g) {
        Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
        Graphics gr = img.getGraphics();
        gr.translate(-g.getX(), -g.getY());
        g.paintComponent(gr, true);
    }

    @FormTest
    void rowNumbersTakeAGutterThatIsNoCell() {
        DataGrid g = show(new DataGrid(people()));
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        int before = b[0];
        g.setRowNumbersVisible(true);
        g.refreshLayout();
        assertTrue(g.isRowNumbersVisible());
        g.getCellBounds(0, 0, b);
        int gutter = b[0] - before;
        assertTrue(gutter > 0, "the first column did not move past the gutter");
        // a tap on a row's number selects no cell, and nothing throws
        int[] cell = at(g, 1, 0);
        tap(g, new int[]{before + gutter / 2, cell[1]});
        assertEquals(1, g.getSelectedRow(), "a tap on a row's number selects the row");
        Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(img.getGraphics(), true);
    }

    @FormTest
    void rightToLeftTheRowNumbersAreAtTheRight() {
        DataGrid g = show(new DataGrid(people()));
        g.setRTL(true);
        g.refreshLayout();
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        // the first column is against the right edge once the direction changes
        assertEquals(g.getWidth(), b[0] + b[2]);
        g.setRowNumbersVisible(true);
        g.refreshLayout();
        g.getCellBounds(0, 0, b);
        assertTrue(g.getHeaderWidth() > 0);
        assertEquals(g.getWidth() - g.getHeaderWidth(), g.getHeaderX());
        assertEquals(g.getHeaderX(), b[0] + b[2], "the first column ends where the gutter begins");
    }

    @FormTest
    void aHeaderAlignmentOverridesTheValues() {
        GridColumn c = new GridColumn(2, "Score");
        assertEquals(-1, c.getHeaderAlignment());
        assertSame(c, c.setHeaderAlignment(Component.CENTER));
        assertEquals(Component.CENTER, c.getHeaderAlignment());
        assertEquals(Component.RIGHT, c.resolveAlignment(Integer.valueOf(3)));
    }

    @FormTest
    void tappingAHeaderSortsAscendingThenDescendingThenNot() {
        DataGrid g = show(new DataGrid(people()));
        tap(g, header(g, 0));
        assertEquals(1, g.getSortDirection(g.getColumn(0)));
        assertEquals("Ann", g.getValueAt(0, g.getColumn(0)));
        tap(g, header(g, 0));
        assertEquals(-1, g.getSortDirection(g.getColumn(0)));
        assertEquals("dana", g.getValueAt(0, g.getColumn(0)));
        tap(g, header(g, 0));
        assertEquals(0, g.getSortDirection(g.getColumn(0)));
        assertEquals(0, g.getModelRow(0));
    }

    @FormTest
    void shiftOnAHeaderAddsASecondSortKey() {
        DataGrid g = show(new DataGrid(people()));
        tap(g, header(g, 2));
        implementation.setShiftKeyDown(true);
        try {
            tap(g, header(g, 0));
        } finally {
            implementation.setShiftKeyDown(false);
        }
        assertEquals(2, g.getSortColumns().size());
        // the 3s ordered by name: Ann, carl
        assertEquals("Ann", g.getValueAt(0, g.getColumn(0)));
        assertEquals("carl", g.getValueAt(1, g.getColumn(0)));
    }

    @FormTest
    void theSelectionStaysOnItsRowsWhenTheyAreSorted() {
        DataGrid g = show(new DataGrid(people()));
        tap(g, at(g, 3, 0));
        assertEquals(3, g.getSelectedRow());
        assertEquals("Bea", g.getValueAt(g.getSelectedRow(), g.getColumn(0)));
        g.sortBy(g.getColumn(0), true);
        assertEquals(1, g.getSelectedRow());
        assertEquals("Bea", g.getValueAt(g.getSelectedRow(), g.getColumn(0)));
        assertTrue(g.isRowSelected(1));
    }

    @FormTest
    void shiftAndControlTapsExtendAndToggle() {
        DataGrid g = show(new DataGrid(people()));
        final int[] events = new int[1];
        g.addSelectionListener(new SelectionListener() {
            @Override
            public void selectionChanged(int oldSelected, int newSelected) {
                events[0]++;
            }
        });
        tap(g, at(g, 0, 0));
        implementation.setShiftKeyDown(true);
        try {
            tap(g, at(g, 2, 0));
        } finally {
            implementation.setShiftKeyDown(false);
        }
        assertEquals(3, g.getSelectedRowCount());
        assertTrue(events[0] >= 2);
        g.setSelectionMode(DataGrid.SelectionMode.SINGLE_ROW);
        assertEquals(1, g.getSelectedRowCount());
    }

    @FormTest
    void aTapOnABooleanCellTogglesItInTheModel() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        tap(g, at(g, 1, 3));
        assertEquals(Boolean.TRUE, m.getValueAt(1, 3));
        assertNull(findEditor(), "a check box needs no editor");
    }

    @FormTest
    void aCellIsEditedInAFieldOverItAndThePaintedCellComesBack() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        assertTrue(g.editCellAt(0, 2));
        assertTrue(g.isEditing());
        TextField tf = findEditor();
        assertNotNull(tf, "the editor is in the layered pane");
        assertEquals("7", tf.getText());
        g.getComponentForm().revalidate();
        int[] cellBounds = new int[4];
        g.getCellBounds(0, 2, cellBounds);
        assertEquals(cellBounds[2], tf.getWidth(), "the editor is as wide as the cell");
        assertEquals(cellBounds[3], tf.getHeight(), "the editor is as tall as the cell");
        assertEquals(g.getAbsoluteX() + cellBounds[0], tf.getAbsoluteX(), "the editor lies over the cell");
        assertEquals(g.getAbsoluteY() + cellBounds[1], tf.getAbsoluteY(), "the editor lies over the cell");
        tf.setText("42");
        g.commitEdit();
        assertFalse(g.isEditing());
        assertEquals(Integer.valueOf(42), m.getValueAt(0, 2), "a number is read back as the type the cell held");
        assertNull(findEditor(), "nothing stays in the hierarchy");

        // Text that is not a number leaves the cell as it was.
        g.editCellAt(0, 2);
        findEditor().setText("lots");
        g.commitEdit();
        assertEquals(Integer.valueOf(42), m.getValueAt(0, 2));

        // A cancelled edit writes nothing.
        g.editCellAt(0, 0);
        findEditor().setText("changed");
        g.cancelEdit();
        assertEquals("dana", m.getValueAt(0, 0));
    }

    @FormTest
    void groupingAfterLayoutWidensTheIndentedColumn() {
        DataGrid g = show(new DataGrid(people()));
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        int plain = b[2];
        g.setGroupColumn(g.getColumn(1));
        g.getCellBounds(1, 0, b);
        assertTrue(b[2] > plain, "the first column makes room for the indent and the arrow, "
                + plain + " -> " + b[2]);
    }

    @FormTest
    void scrollingCommitsTheEdit() {
        DefaultTableModel m = big(200);
        DataGrid g = show(new DataGrid(m));
        g.editCellAt(0, 0);
        findEditor().setText("edited");
        g.scrollTo(0, g.getRowHeight() * 20);
        assertFalse(g.isEditing());
        assertEquals("edited", m.getValueAt(0, 0));
    }

    @FormTest
    void aColumnTheModelOrTheColumnForbidsIsNotEdited() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"a"}, new Object[][]{{"x"}}, false);
        DataGrid g = show(new DataGrid(m));
        assertFalse(g.editCellAt(0, 0));
        DefaultTableModel e = people();
        DataGrid g2 = show(new DataGrid(e));
        g2.getColumn(0).setEditable(false);
        assertFalse(g2.editCellAt(0, 0));
    }

    // An editor takes the focus on a later EDT cycle; what a keyboard types meanwhile reaches
    // the grid, which dropped it: "Revenue" became "R".
    @FormTest
    void aWordTypedBeforeTheEditorHasTheFocusIsTypedWhole() {
        implementation.setHardwareGameKeysSupported(false);
        try {
            DefaultTableModel m = people();
            DataGrid g = show(new DataGrid(m));
            tap(g, at(g, 0, 0));
            for (char c : "Rev nuex".toCharArray()) {
                g.keyPressed(c);
                g.keyReleased(c);
            }
            g.keyPressed(8);
            g.keyReleased(8);
            assertTrue(g.isEditing());
            TextField t = findEditor();
            assertNotNull(t);
            assertEquals("Rev nue", t.getText(), "every key, a space and a backspace included");
            g.commitEdit();
            assertEquals("Rev nue", m.getValueAt(0, 0));

            // once the focus has left the grid the editor has text of its own, which a key
            // reaching the grid later must not overwrite
            tap(g, at(g, 1, 0));
            g.keyPressed('a');
            g.keyReleased('a');
            TextField second = findEditor();
            assertNotNull(second);
            g.focusLost();
            second.setText("typed in the editor");
            g.keyPressed('b');
            g.keyReleased('b');
            assertEquals("typed in the editor", second.getText());
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    // Typing overlaps: the next key goes down before the last one comes up. The grid kept only
    // the last key pressed, so the first release matched nothing and "Qu" typed that way opened
    // no edit and lost both letters, and a pair overlapping once the edit was open lost both.
    @FormTest
    void overlappingKeysTypeEveryLetterInTheOrderTheyWentDown() {
        implementation.setHardwareGameKeysSupported(false);
        try {
            DefaultTableModel m = people();
            DataGrid g = show(new DataGrid(m));
            tap(g, at(g, 0, 0));
            g.keyPressed('Q');
            g.keyPressed('u');
            g.keyReleased('Q');
            g.keyReleased('u');
            assertTrue(g.isEditing(), "the first release opens the cell");
            // and once it is open, before the editor has the focus, released the other way
            g.keyPressed('a');
            g.keyPressed('r');
            g.keyReleased('r');
            g.keyReleased('a');
            TextField t = findEditor();
            assertNotNull(t);
            assertEquals("Quar", t.getText());
            g.commitEdit();
            assertEquals("Quar", m.getValueAt(0, 0));

            // the edit opens on the first key up, with every key down by then
            tap(g, at(g, 1, 0));
            g.keyPressed('x');
            g.keyPressed('y');
            g.keyReleased('y');
            assertTrue(g.isEditing());
            g.keyReleased('x');
            TextField second = findEditor();
            assertNotNull(second);
            assertEquals("xy", second.getText());
            g.commitEdit();

            // a key still down when an edit ends opens no new one when it comes up
            tap(g, at(g, 0, 1));
            g.keyPressed('k');
            g.keyReleased('k');
            g.keyPressed('m');
            g.commitEdit();
            assertFalse(g.isEditing());
            g.keyReleased('m');
            assertFalse(g.isEditing(), "the release of a key typed into an edit that ended");

            // a held key repeats, going down again without coming up: typed once per repeat
            tap(g, at(g, 2, 1));
            g.keyPressed('z');
            g.keyRepeated('z');
            assertTrue(g.isEditing());
            TextField held = findEditor();
            assertNotNull(held);
            assertEquals("z", held.getText(), "the repeat that opened the cell typed it once");
            g.keyRepeated('z');
            g.keyReleased('z');
            assertEquals("zz", held.getText());
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void aTypedKeyWhoseReleaseNeverCameIsNotTypedIntoTheNextCell() {
        // A release can fail to reach the grid: a port that reports it with another code
        // (Shift let go first), a dialog that took the focus. The key it never released
        // was typed into whichever cell the next letter opened.
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        tap(g, at(g, 0, 0));
        int right = keyFor(Display.GAME_RIGHT);
        g.keyPressed('Q');
        g.keyPressed(right);
        g.keyReleased(right);
        assertFalse(g.isEditing());
        assertEquals(1, g.getSelectedColumn(), "the arrow moved on");
        g.keyPressed('x');
        g.keyReleased('x');
        TextField t = findEditor();
        assertNotNull(t);
        assertEquals("x", t.getText(), "the arrow ended the key that was never released");
        g.commitEdit();

        // a tap moves on too
        tap(g, at(g, 1, 0));
        g.keyPressed('K');
        tap(g, at(g, 2, 0));
        g.keyPressed('y');
        g.keyReleased('y');
        TextField second = findEditor();
        assertNotNull(second);
        assertEquals("y", second.getText(), "the tap ended the key that was never released");
    }

    @FormTest
    void typingOnASelectedCellReplacesItWhereLettersAreNoGameKeys() {
        // iOS and the Mac answer -1, not 0, for a key that is no game key: every letter then
        // looked like one and typing into a selected cell did nothing
        implementation.setHardwareGameKeysSupported(false);
        try {
            DefaultTableModel m = people();
            DataGrid g = show(new DataGrid(m));
            tap(g, at(g, 0, 0));
            assertFalse(g.isEditing());
            g.keyPressed('Q');
            g.keyReleased('Q');
            assertTrue(g.isEditing(), "a typed letter opens the cell");
            TextField t = findEditor();
            assertNotNull(t);
            assertEquals("Q", t.getText(), "the letter replaces the content, typed once");
            g.commitEdit();
            assertEquals("Q", m.getValueAt(0, 0));
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void frozenColumnsWiderThanHalfTheGridStillLeaveSomethingToScroll() {
        String[] names = new String[12];
        Object[][] data = new Object[3][12];
        for (int c = 0; c < 12; c++) {
            names[c] = "c" + c;
            for (int r = 0; r < 3; r++) {
                data[r][c] = "v" + r + c;
            }
        }
        DataGrid g = show(new DataGrid(new DefaultTableModel(names, data, true)));
        for (int c = 0; c < 12; c++) {
            // each column a third of the grid: five frozen are far wider than it
            g.getColumn(c).setWidthMM(Display.getInstance().convertToPixels(1) <= 0 ? 30
                    : g.getWidth() / 3f / Display.getInstance().convertToPixels(1));
        }
        g.setFrozenColumns(5);
        g.refreshLayout();
        int[] before = new int[4];
        g.getCellBounds(0, 4, before);
        g.scrollTo(g.getWidth(), 0);
        g.refreshLayout();
        int[] after = new int[4];
        g.getCellBounds(0, 4, after);
        assertTrue(before[0] != after[0], "the fifth frozen column scrolls: it does not fit in half the grid");
        int[] first = new int[4];
        g.getCellBounds(0, 0, first);
        assertTrue(first[0] < g.getWidth() / 2, "the first one still stays put");
        assertEquals(5, g.getFrozenColumns(), "the count that was set is kept, for saving");
    }

    private TextField findEditor() {
        Form f = Display.getInstance().getCurrent();
        Container layer = f.getFormLayeredPane(DataGrid.class, true);
        return find(layer);
    }

    private static TextField find(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof TextField) {
                return (TextField) k;
            }
            if (k instanceof Container) {
                TextField t = find((Container) k);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    @FormTest
    void theKeyboardMovesTheLeadAndScrollsToIt() {
        DataGrid g = show(new DataGrid(big(500)));
        g.setSelectedRow(0);
        int down = keyFor(Display.GAME_DOWN);
        for (int i = 0; i < 100; i++) {
            g.keyPressed(down);
        }
        assertEquals(100, g.getSelectedRow());
        int top = g.getOffsetY() / g.getRowHeight();
        int bottom = (g.getOffsetY() + g.getBodyHeight()) / g.getRowHeight();
        assertTrue(top <= 100 && 100 <= bottom, "row 100 is on screen: " + top + ".." + bottom);
    }

    private int keyFor(int gameAction) {
        for (int k = -200; k < 300; k++) {
            if (Display.getInstance().getGameAction(k) == gameAction) {
                return k;
            }
        }
        throw new AssertionError("no key for game action " + gameAction);
    }

    // The topmost y in the grid's picture where column 0 painted red, or -1.
    private static int redRowY(DataGrid g) {
        Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
        Graphics gr = img.getGraphics();
        gr.translate(-g.getX(), -g.getY());
        g.paintComponent(gr, true);
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        int x = b[0] + b[2] / 2;
        for (int y = 0; y < img.getHeight(); y++) {
            if ((rgb[y * w + x] & 0xffffff) == 0xff0000) {
                return y;
            }
        }
        return -1;
    }

    @FormTest
    void frozenRowsStayUnderTheHeaderWhileTheBodyScrolls() {
        DataGrid g = new DataGrid(big(500));
        g.setFrozenRows(2);
        g.getColumn(0).setRenderer(new GridCellRenderer() {
            public void paint(Graphics gr, GridCell cell, int x, int y, int width, int height) {
                if (cell.getRow() == 1) {
                    gr.setColor(0xff0000);
                    gr.fillRect(x, y, width, height);
                }
            }

            public int getPreferredWidth(GridCell cell) {
                return 10;
            }
        });
        show(g);
        assertEquals(2, g.getFrozenRows());
        int rh = g.getRowHeight();
        int[] b = new int[4];
        g.getCellBounds(1, 0, b);
        int frozenTop = b[1];
        assertEquals(g.getHeaderHeight() - rh, frozenTop, "the frozen rows end the top header");
        int paintedBefore = redRowY(g);
        assertTrue(paintedBefore >= 0, "the frozen row was not painted");
        g.getCellBounds(2, 0, b);
        int bodyTop = b[1];
        assertEquals(g.getHeaderHeight(), bodyTop, "the first body row starts under the frozen ones");
        g.scrollTo(0, rh * 10);
        assertTrue(g.getOffsetY() > 0, "the grid must scroll for this test");
        g.getCellBounds(1, 0, b);
        assertEquals(frozenTop, b[1], "the frozen row does not move");
        assertEquals(paintedBefore, redRowY(g), "the frozen row paints where it was");
        g.getCellBounds(2, 0, b);
        assertEquals(bodyTop - g.getOffsetY(), b[1], "the others scroll");
        tap(g, at(g, 1, 0));
        assertEquals(1, g.getSelectedRow(), "a tap on the frozen row selects it");
        tap(g, at(g, 20, 1));
        assertEquals(20, g.getSelectedRow(), "a tap on the body below picks the row painted there");
    }

    @FormTest
    void aLeadBelowTheFrozenRowsScrollsInBelowThem() {
        DataGrid g = show(new DataGrid(big(500)));
        g.setFrozenRows(3);
        g.refreshLayout();
        g.setSelectedRow(0);
        int down = keyFor(Display.GAME_DOWN);
        for (int i = 0; i < 2; i++) {
            g.keyPressed(down);
        }
        assertEquals(0, g.getOffsetY(), "a frozen lead does not scroll");
        for (int i = 0; i < 98; i++) {
            g.keyPressed(down);
        }
        assertEquals(100, g.getSelectedRow());
        int[] b = new int[4];
        g.getCellBounds(100, 0, b);
        assertTrue(b[1] >= g.getHeaderHeight(), "the lead is not under the frozen rows: " + b[1]);
        assertTrue(b[1] + b[3] <= g.getHeaderHeight() + g.getBodyHeight(), "the lead is in view: " + b[1]);
        // and back up to the row just under the frozen ones
        int up = keyFor(Display.GAME_UP);
        for (int i = 0; i < 97; i++) {
            g.keyPressed(up);
        }
        assertEquals(3, g.getSelectedRow());
        g.getCellBounds(3, 0, b);
        assertEquals(g.getHeaderHeight(), b[1], "the row scrolled in right below the frozen rows");
    }

    @FormTest
    void frozenRowsAndColumnsTogether() {
        DataGrid g = new DataGrid(big(500));
        g.getColumn(1).setFlex(0).setMaxWidthMM(4000).setWidthMM(Display.getInstance().getDisplayWidth() * 2);
        g.setFrozenColumns(1);
        g.setFrozenRows(1);
        g.setRowNumbersVisible(true);
        show(g);
        int[] corner = new int[4];
        g.getCellBounds(0, 0, corner);
        int[] top = new int[4];
        g.getCellBounds(0, 1, top);
        g.scrollTo(50, g.getRowHeight() * 10);
        assertTrue(g.getOffsetX() > 0 && g.getOffsetY() > 0, "the grid must scroll both ways");
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        assertArrayEquals(corner, b, "the frozen corner stays put");
        g.getCellBounds(0, 1, b);
        assertEquals(top[1], b[1], "a frozen row keeps its place up and down");
        assertEquals(top[0] - g.getOffsetX(), b[0], "and scrolls sideways");
        int[] body = new int[4];
        g.getCellBounds(30, 0, body);
        assertEquals(corner[0], body[0], "a frozen column keeps its place sideways");
        tap(g, at(g, 0, 0));
        assertEquals(0, g.getSelectedRow());
        tap(g, at(g, 30, 0));
        assertEquals(30, g.getSelectedRow());
        paint(g);
    }

    @FormTest
    void frozenColumnsStayInTheLeftHeader() {
        DataGrid g = show(new DataGrid(people()));
        g.setFrozenColumns(1);
        g.refreshLayout();
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        assertEquals(b[2], g.getHeaderWidth(), "the frozen column is the left header");
        g.getCellBounds(0, 1, b);
        int before = b[0];
        // wider than any screen, at any density
        g.getColumn(1).setWidthMM(Display.getInstance().getDisplayWidth() * 2);
        g.refreshColumns();
        g.refreshLayout();
        g.scrollTo(50, 0);
        int[] f = new int[4];
        g.getCellBounds(0, 0, f);
        assertEquals(0, f[0], "the frozen column does not move");
        g.getCellBounds(0, 1, b);
        assertEquals(before - g.getOffsetX(), b[0], "the others scroll");
        assertTrue(g.getOffsetX() > 0);
    }

    @FormTest
    void draggingAHeaderEdgeResizesAndTheHeaderMovesAColumn() {
        DataGrid g = show(new DataGrid(people()));
        g.setDragEdits(true);
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        int edge = b[0] + b[2] - 1;
        int y = g.getHeaderHeight() / 2;
        int w0 = b[2];
        drag(g, edge, y, edge + 60, y);
        g.refreshLayout();
        g.getCellBounds(0, 0, b);
        assertEquals(w0 + 60, b[2], 2, "the column is as wide as the drag made it");
        assertTrue(g.getColumn(0).getWidthMM() > 0, "and keeps the width");

        GridColumn first = g.getColumn(0);
        int[] h0 = header(g, 0);
        int[] h2 = header(g, 2);
        drag(g, h0[0], h0[1], h2[0], h2[1]);
        assertSame(first, g.getColumn(2), "the header was dropped on the third column");
    }

    @FormTest
    void groupRowsOpenAndCloseWithATap() {
        DataGrid g = show(new DataGrid(people()));
        g.getColumn(2).setAggregate(GridAggregate.SUM);
        g.setGroupColumn(g.getColumn(1));
        assertEquals(6, g.getRowCount());
        assertTrue(g.isGroupRow(0));
        assertEquals("blue", g.getValueAt(0, g.getColumn(1)));
        assertEquals(Long.valueOf(12), g.getValueAt(0, g.getColumn(2)));
        tap(g, at(g, 0, 2));
        assertEquals(4, g.getRowCount());
        assertFalse(g.isExpanded(0));
        g.expandAll();
        assertEquals(6, g.getRowCount());
    }

    @FormTest
    void aTreeOpensWithItsArrowAndTheKeyboard() {
        GridRowsTest.PathTree m = new GridRowsTest.PathTree();
        DataGrid g = show(new DataGrid(m));
        assertTrue(g.isTree());
        assertEquals(3, g.getRowCount());
        int[] b = new int[4];
        g.getCellBounds(0, 0, b);
        // The arrow is at the start of a root's cell.
        tap(g, new int[]{b[0] + Display.getInstance().convertToPixels(2), b[1] + b[3] / 2});
        assertEquals(5, g.getRowCount());
        assertEquals("a/2", g.getNode(1));
        assertEquals(1, g.getDepth(1));

        g.setSelectedRow(2);
        g.keyPressed(keyFor(Display.GAME_RIGHT));
        assertTrue(g.isExpanded(2), "right opens a/1");
        assertEquals(6, g.getRowCount());
        g.keyPressed(keyFor(Display.GAME_LEFT));
        assertFalse(g.isExpanded(2), "left closes it");
        g.keyPressed(keyFor(Display.GAME_LEFT));
        assertEquals(0, g.getSelectedRow(), "left on a closed child goes to its parent");

        // The selection follows its rows when a node above them closes.
        g.setSelectedRow(3);
        assertEquals("b", g.getNode(3));
        g.setExpanded(0, false);
        assertEquals(1, g.getSelectedRow());
        assertEquals("b", g.getNode(g.getSelectedRow()));
    }

    @FormTest
    void aTreeCellIsEditedThroughTheTreeModel() {
        GridRowsTest.PathTree m = new GridRowsTest.PathTree();
        DataGrid g = show(new DataGrid(m));
        assertTrue(g.editCellAt(1, 1));
        findEditor().setText("11");
        g.commitEdit();
        assertEquals(Integer.valueOf(11), m.getValueAt("b", 1));
    }

    /// A million rows cost a paint what the rows on screen cost: the model is
    /// asked for the values of those rows and no others.
    @FormTest
    void aPaintReadsOnlyTheRowsOnScreen() {
        final int n = 1000000;
        final int[] reads = new int[1];
        final int[] maxRow = new int[1];
        AbstractTableModel m = new AbstractTableModel() {
            @Override
            public int getRowCount() {
                return n;
            }

            @Override
            public int getColumnCount() {
                return 3;
            }

            @Override
            public String getColumnName(int i) {
                return "c" + i;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Object getValueAt(int row, int column) {
                reads[0]++;
                maxRow[0] = Math.max(maxRow[0], row);
                return "r" + row;
            }

            @Override
            public void setValueAt(int row, int column, Object o) {
            }

            @Override
            public void addDataChangeListener(com.codename1.ui.events.DataChangedListener d) {
            }

            @Override
            public void removeDataChangeListener(com.codename1.ui.events.DataChangedListener d) {
            }
        };
        DataGrid g = show(new DataGrid(m));
        for (int i = 0; i < 3; i++) {
            g.getColumn(i).setWidthMM(20);
        }
        g.refreshColumns();
        g.refreshLayout();
        g.scrollTo(0, g.getRowHeight() * 500000);
        int onScreen = g.getBodyHeight() / g.getRowHeight() + 2;
        reads[0] = 0;
        maxRow[0] = 0;
        Image img = Image.createImage(Math.max(1, g.getWidth()), Math.max(1, g.getHeight()));
        Graphics gr = img.getGraphics();
        gr.translate(-g.getX(), -g.getY());
        g.paint(gr);
        assertTrue(reads[0] > 0, "the visible cells were read");
        assertTrue(reads[0] <= onScreen * 3, "only the rows on screen were read: " + reads[0]);
        assertTrue(maxRow[0] < 500000 + onScreen && maxRow[0] >= 500000);
    }

    @FormTest
    void aModelChangeIsShownAndTheSelectionKept() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        g.sortBy(g.getColumn(0), true);
        g.setSelectedRow(0);
        assertEquals("Ann", g.getValueAt(0, g.getColumn(0)));
        m.addRow("Aaron", "green", Integer.valueOf(1), Boolean.TRUE);
        assertEquals(5, g.getRowCount());
        assertEquals("Aaron", g.getValueAt(0, g.getColumn(0)), "the new row sorts first");
        assertEquals("Ann", g.getValueAt(g.getSelectedRow(), g.getColumn(0)), "the selection stayed on Ann");
    }

    @FormTest
    void aFilterShowsOnlyMatchingRows() {
        DataGrid g = show(new DataGrid(people()));
        g.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                Object v = row.getValue(2);
                return v instanceof Integer && ((Integer) v).intValue() > 5;
            }
        });
        assertEquals(2, g.getRowCount());
        assertEquals(3, g.getModelRow(1));
        assertEquals(-1, g.getViewRow(1));
        g.setFilter(null);
        assertEquals(4, g.getRowCount());
    }

    @FormTest
    void selectingTheOnlyShownRowDoesNotSelectEveryRowWhenTheFilterClears() {
        DataGrid g = show(new DataGrid(people()));
        g.setSelectionMode(DataGrid.SelectionMode.MULTIPLE_ROWS);
        g.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                return "Bea".equals(row.getValue(0));
            }
        });
        g.setSelectedRow(0);
        g.setFilter(null);
        assertEquals(1, g.getSelectedRows().length);
        assertEquals("Bea", g.getValueAt(g.getSelectedRow(), g.getColumn(0)));

        // Select all is remembered as select all.
        g.selectAll();
        g.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                return "Bea".equals(row.getValue(0));
            }
        });
        g.setFilter(null);
        assertEquals(4, g.getSelectedRows().length);
    }

    @FormTest
    void insertingAndRemovingModelRowsKeepsTheSelectionOnItsRecord() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        g.setSelectedRow(2);
        m.insertRow(0, "zed", "green", Integer.valueOf(1), Boolean.TRUE);
        assertEquals("carl", g.getValueAt(g.getSelectedRow(), g.getColumn(0)));
        m.addRow("yan", "green", Integer.valueOf(2), Boolean.TRUE);
        assertEquals("carl", g.getValueAt(g.getSelectedRow(), g.getColumn(0)), "an appended row moves nothing");
        // A removal does not say which row went, so the selection is let go
        // rather than left on the record that slid into its place.
        m.removeRow(0);
        assertEquals(-1, g.getSelectedRow());
    }

    // A record inserted above the one being edited -- someone else's, in a shared model --
    // must neither throw the typing away nor have it written over the record that slid
    // into its place: the edit goes down with its own record and lands there.
    @FormTest
    void aRowInsertedWhileEditingKeepsTheEditOnItsOwnRecord() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        assertTrue(g.editCellAt(1, 0));
        findEditor().setText("changed");
        m.insertRow(0, "zed", "green", Integer.valueOf(1), Boolean.TRUE);
        assertTrue(g.isEditing(), "still editing");
        assertEquals(2, g.getEditingRow(), "on the record it was editing");
        g.commitEdit();
        assertEquals("zed", m.getValueAt(0, 0), "the new record was not written");
        assertEquals("dana", m.getValueAt(1, 0), "nor the record that slid into its place");
        assertEquals("changed", m.getValueAt(2, 0), "the edit landed on its record");
        // the record being edited going away does close it, with nothing written
        assertTrue(g.editCellAt(2, 0));
        findEditor().setText("gone");
        m.removeRow(2);
        assertFalse(g.isEditing());
        assertFalse(g.editCellAt(99, 0), "a row past the end is not editable");
    }

    private static DefaultTableModel big(int n) {
        Object[][] rows = new Object[n][];
        for (int i = 0; i < n; i++) {
            rows[i] = new Object[]{"row " + i, Integer.valueOf(i)};
        }
        return new DefaultTableModel(new String[]{"Name", "N"}, rows, true);
    }

    // Right to left the first column is at the right edge, and every tap
    // lands on the column painted under it.
    @FormTest
    void rightToLeftPutsTheFirstColumnAtTheRightAndTapsHitWhatIsPainted() {
        DataGrid g = new DataGrid(people());
        g.setRTL(true);
        show(g);
        int[] first = new int[4];
        int[] last = new int[4];
        g.getCellBounds(0, 0, first);
        g.getCellBounds(0, 3, last);
        assertTrue(first[0] > last[0], "column 0 is right of column 3");
        assertTrue(first[0] + first[2] <= g.getWidth(), "column 0 inside the grid");
        tap(g, header(g, 2));
        assertEquals(1, g.getSortDirection(g.getColumn(2)), "the tapped header sorts");
        tap(g, at(g, 1, 0));
        assertEquals(1, g.getSelectedRow());
    }

    // A frozen column stays at the right; the rest scroll leftward, and a
    // tap still finds the column painted where it lands.
    @FormTest
    void rightToLeftFreezesAtTheRightAndScrollsLeftward() {
        DataGrid g = new DataGrid(people());
        g.setRTL(true);
        for (int i = 0; i < 4; i++) {
            g.getColumn(i).setFlex(0).setMaxWidthMM(400).setWidthMM(300);
        }
        g.setFrozenColumns(1);
        show(g);
        assertTrue(g.getMaxOffsetX() > 0, "the grid must scroll for this test");
        assertEquals(g.getWidth() - g.getHeaderWidth(), g.getHeaderX(), "frozen region on the right");
        assertEquals(0, g.getBodyX());
        int[] frozen = new int[4];
        g.getCellBounds(0, 0, frozen);
        assertEquals(g.getHeaderX(), frozen[0]);
        int[] before = new int[4];
        g.getCellBounds(0, 1, before);
        assertEquals(g.getBodyWidth(), before[0] + before[2], "column 1 starts at the body's right edge");
        g.scrollTo(g.getMaxOffsetX(), 0);
        int[] lastCol = new int[4];
        g.getCellBounds(0, 3, lastCol);
        assertEquals(0, lastCol[0], "scrolled to the end, the last column is at the left edge");
        tap(g, at(g, 2, 3));
        assertEquals(3, g.getSelectedColumn() < 0 ? 3 : g.getSelectedColumn());
        assertEquals(2, g.getSelectedRow());
        int[] frozenNow = new int[4];
        g.getCellBounds(0, 0, frozenNow);
        assertEquals(g.getHeaderX(), frozenNow[0], "the frozen column does not scroll");
    }

    // An empty row is still read out as something, and an empty cell adds no
    // comma of its own to a row's label.
    @FormTest
    void anEmptyRowAndAnEmptyCellAreReadSensibly() {
        DataGrid g = show(new DataGrid(new DefaultTableModel(new String[]{"A", "B", "C"}, new Object[][]{
                {"x", null, "z"},
                {null, null, null},
        }, true)));
        List<AccessibilityNode> nodes = g.getSemantics().getChildProvider().getAccessibilityChildren(g);
        assertEquals("x, z", nodes.get(1).getLabel());
        assertEquals("Row 2", nodes.get(2).getLabel());
        AccessibilityNode empty = nodes.get(1).getChildren().get(1);
        assertEquals("B", empty.getLabel(), "an empty cell is its column, not \"B: \"");
        assertNull(empty.getValue());
        assertEquals("x", nodes.get(1).getChildren().get(0).getValue());
        int[] cell = new int[4];
        g.getCellBounds(0, 0, cell);
        assertNotNull(nodes.get(1).getBounds(), "a row has an area of its own");
        assertEquals(cell[1], nodes.get(1).getBounds().getY());
        assertEquals(cell[3], nodes.get(1).getBounds().getHeight(), "one row high, not the grid");

        g.setRowNumbersVisible(true);
        nodes = g.getSemantics().getChildProvider().getAccessibilityChildren(g);
        assertEquals("B1", nodes.get(1).getChildren().get(1).getLabel(), "numbered rows name a cell as B1");
    }

    // A sheet's row is read by the number beside it, filled or not, and each value once, on
    // its cell. Named by its contents, row 2 became "Revenue" once B2 was typed into.
    @FormTest
    void aNumberedRowIsItsNumberAndItsValuesAreReadOnTheirCells() {
        DataGrid g = show(new DataGrid(new DefaultTableModel(new String[]{"A", "B"}, new Object[][]{
                {null, null},
                {null, "Revenue"},
        }, true)));
        g.setRowNumbersVisible(true);
        List<AccessibilityNode> nodes = g.getSemantics().getChildProvider().getAccessibilityChildren(g);
        assertEquals("Row 1", nodes.get(1).getLabel());
        AccessibilityNode filled = nodes.get(2);
        assertEquals("Row 2", filled.getLabel());
        assertNull(filled.getValue(), "the row does not read its cells' values again");
        assertEquals("B2", filled.getChildren().get(1).getLabel());
        assertEquals("Revenue", filled.getChildren().get(1).getValue());
    }

    // A screen reader is told the grid's header and its visible rows, and a
    // row keeps its node through a sort.
    @FormTest
    void theGridDescribesItsHeaderAndRowsToAccessibility() {
        DataGrid g = show(new DataGrid(people()));
        assertEquals(AccessibilityRole.GRID, g.getSemantics().getRole());
        List<AccessibilityNode> nodes = g.getSemantics().getChildProvider().getAccessibilityChildren(g);
        assertEquals(5, nodes.size(), "a header and four rows");
        AccessibilityNode head = nodes.get(0);
        assertEquals(4, head.getChildren().size());
        assertEquals(AccessibilityRole.COLUMN_HEADER, head.getChildren().get(0).getRole());
        assertEquals("Name", head.getChildren().get(0).getLabel());
        AccessibilityNode dana = nodes.get(1);
        assertEquals(AccessibilityRole.ROW, dana.getRole());
        assertTrue(dana.getLabel().startsWith("dana, red, 7"), dana.getLabel());
        assertEquals("Name", dana.getChildren().get(0).getLabel());
        assertEquals("dana", dana.getChildren().get(0).getValue());
        String key = dana.getVirtualKey();
        g.sortBy(g.getColumn(0), true);
        nodes = g.getSemantics().getChildProvider().getAccessibilityChildren(g);
        assertEquals("ascending", nodes.get(0).getChildren().get(0).getValue());
        AccessibilityNode found = null;
        for (AccessibilityNode n : nodes) {
            if (key.equals(n.getVirtualKey())) {
                found = n;
            }
        }
        assertNotNull(found, "the row keeps its key through a sort");
        assertTrue(found.getLabel().startsWith("dana"));
    }

    @FormTest
    void aCellRangeStretchesFromItsFirstCellAndPaints() {
        DataGrid g = show(new DataGrid(people()));
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        tap(g, at(g, 0, 0));
        implementation.setShiftKeyDown(true);
        try {
            tap(g, at(g, 2, 1));
        } finally {
            implementation.setShiftKeyDown(false);
        }
        assertEquals(3, g.getSelectedRowCount());
        assertArrayEquals(new int[] {0, 1}, g.getSelectedColumnRange());
        tap(g, at(g, 1, 1));
        assertEquals(1, g.getSelectedRowCount());
        assertArrayEquals(new int[] {1, 1}, g.getSelectedColumnRange());
        g.selectCells(2, 1, 0, 0);
        assertEquals(3, g.getSelectedRowCount());
        assertEquals(0, g.getSelectedRow());
        assertArrayEquals(new int[] {0, 1}, g.getSelectedColumnRange());
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(g.getWidth(), g.getHeight());
        g.paintComponent(img.getGraphics(), true);
    }

    @FormTest
    void aTapOnMergedCellsChoosesTheOneThatShows() {
        DataGrid g = show(new DataGrid(people()));
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{2, 1, 1, 0}});
        assertArrayEquals(new int[] {1, 0, 2, 1}, g.getMergedCells()[0], "corners are put in order");
        tap(g, at(g, 2, 1));
        assertEquals(1, g.getSelectedRow());
        assertEquals(0, g.getSelectedColumn());
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(g.getWidth(), g.getHeight());
        g.paintComponent(img.getGraphics(), true);
        g.setMergedCells(null);
        assertEquals(0, g.getMergedCells().length);
    }

    // A right click on a cell outside the selection selects that cell before the menu opens,
    // so the menu acts on what was clicked; one inside the selection keeps it. The form gives
    // a right click to the menu and never to the grid, so the selection stayed where it was
    // and Cut or Delete reached cells the user had not pointed at.
    @FormTest
    void aRightClickSelectsTheCellUnderItForTheMenu() {
        DataGrid g = show(new DataGrid(people()));
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        final int[] seen = new int[2];
        g.addContextMenuListener(new com.codename1.ui.events.ActionListener() {
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                DataGrid grid = (DataGrid) evt.getSource();
                seen[0] = grid.getSelectedRow();
                seen[1] = grid.getSelectedColumn();
                evt.consume();
            }
        });
        g.selectCells(0, 0, 1, 1);
        rightClick(g, at(g, 1, 0));
        assertEquals(1, seen[0], "inside the selection: it stays");
        assertEquals(2, g.getSelectedRowCount());
        rightClick(g, at(g, 3, 2));
        assertEquals(3, seen[0], "outside it: the cell clicked is selected for the menu");
        assertEquals(2, seen[1]);
        assertEquals(1, g.getSelectedRowCount());
    }

    private void rightClick(DataGrid g, int[] p) {
        implementation.setPointerEventMetadata(com.codename1.ui.events.PointerEvent.BUTTON_SECONDARY,
                com.codename1.ui.events.PointerEvent.MASK_SECONDARY, com.codename1.ui.events.PointerEvent.TYPE_MOUSE,
                1f, 0, 0, 0, 0, false);
        try {
            Display.getInstance().getCurrent().pointerPressed(g.getAbsoluteX() + p[0], g.getAbsoluteY() + p[1]);
        } finally {
            implementation.resetPointerEventMetadata();
        }
    }

    // A cell selected before the grid's first layout was refused: the visible columns are
    // counted when it is laid out, so every column was out of range and a new spreadsheet
    // opened with nothing selected.
    @FormTest
    void aCellSelectedBeforeTheFirstLayoutIsSelected() {
        DataGrid g = new DataGrid(people());
        g.setSelectedCell(1, 1);
        assertEquals(1, g.getSelectedRow());
        assertEquals(1, g.getSelectedColumn());
    }

    /// Records where each cell is painted: row, column, x, width and whether it is selected.
    private static final class Recorder extends DefaultGridCellRenderer {
        static final int SELECTED = 0x123456;
        final java.util.List<int[]> painted = new java.util.ArrayList<int[]>();
        final java.util.List<int[]> clips = new java.util.ArrayList<int[]>();

        @Override
        public void paint(Graphics gr, GridCell cell, int x, int y, int width, int height) {
            painted.add(new int[] {cell.getRow(), cell.getColumn().getModelColumn(), x, width, cell.getStyle().getBgColor() == SELECTED ? 1 : 0});
            clips.add(new int[] {gr.getClipX(), gr.getClipWidth()});
        }

        int[] only(int row, int column) {
            for (int[] p : painted) {
                if (p[0] == row && p[1] == column) {
                    return p;
                }
            }
            return null;
        }
    }

    private Recorder paintSheet(DataGrid g) {
        Recorder rec = new Recorder();
        java.util.Hashtable theme = new java.util.Hashtable();
        theme.put("DataGridRow.sel#bgColor", "123456");
        com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(theme);
        g.setDefaultRenderer(rec);
        g.setRowNumbersVisible(true);
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        g.setMergedCells(new int[][] {{0, 0, 0, 2}});
        show(g);
        g.selectCells(1, 1, 2, 2);
        Image img = Image.createImage(g.getWidth(), g.getHeight());
        Graphics gr = img.getGraphics();
        gr.translate(-g.getAbsoluteX(), -g.getAbsoluteY());
        rec.painted.clear();
        rec.clips.clear();
        g.paint(gr);
        return rec;
    }

    private static int width(DataGrid g, int from, int to) {
        int w = 0;
        int[] b = new int[4];
        for (int c = from; c <= to; c++) {
            g.getCellBounds(1, c, b);
            w += b[2];
        }
        return w;
    }

    @FormTest
    void aSelectedRangeIsPaintedSelected() {
        DataGrid g = new DataGrid(people());
        g.setFrozenRows(1);
        g.setFrozenColumns(1);
        Recorder rec = paintSheet(g);
        assertEquals(1, rec.only(1, 1)[4], "inside the range");
        assertEquals(1, rec.only(2, 2)[4]);
        assertEquals(0, rec.only(1, 0)[4], "beside it");
        assertEquals(0, rec.only(3, 1)[4], "below it");
    }

    @FormTest
    void aMergeAcrossTheFrozenColumnIsOneCellInBothBands() {
        DataGrid g = new DataGrid(people());
        g.setFrozenRows(1);
        g.setFrozenColumns(1);
        Recorder rec = paintSheet(g);
        int whole = width(g, 0, 2);
        int bands = 0;
        for (int[] p : rec.painted) {
            if (p[0] == 0 && p[1] == 0 && p[3] > whole - 3) {
                bands++;
                assertTrue(p[3] <= whole, "as wide as the merge: " + p[3] + " of " + whole);
            }
        }
        assertEquals(2, bands, "its content is laid out over the whole merge on each side of the frozen edge");
    }

    @FormTest
    void aMergeAndARangeAreMirroredRightToLeft() {
        DataGrid g = new DataGrid(people());
        g.setRTL(true);
        Recorder rec = paintSheet(g);
        int[] last = new int[4];
        g.getCellBounds(1, 2, last);
        boolean found = false;
        for (int[] p : rec.painted) {
            if (p[0] == 0 && p[1] == 0 && Math.abs(p[3] - width(g, 0, 2)) < 3) {
                found = true;
                assertEquals(g.getX() + last[0], p[2], "it starts at its last column, the leftmost one");
            }
        }
        assertTrue(found, "the merge is as wide as its columns");
        assertEquals(1, rec.only(1, 1)[4]);
    }

    @FormTest
    void cellsCanBeSelectedBeforeTheGridIsShown() {
        DataGrid g = new DataGrid(people());
        g.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        g.selectCells(1, 1, 2, 2);
        assertArrayEquals(new int[] {1, 2}, g.getSelectedRows());
        show(g);
        assertArrayEquals(new int[] {1, 2}, g.getSelectedRows());
        assertArrayEquals(new int[] {1, 2}, g.getSelectedColumnRange());
    }

    @FormTest
    void aMergedTitleDoesNotWidenItsFirstColumn() {
        DefaultTableModel m = people();
        DataGrid g = show(new DataGrid(m));
        int[] b = new int[4];
        g.getCellBounds(1, 0, b);
        int plain = b[2];
        m.setValueAt(0, 0, "a title that is much longer than any of the names under it");
        g.setMergedCells(new int[][] {{0, 0, 0, 3}});
        g.refreshLayout();
        g.getCellBounds(1, 0, b);
        assertEquals(plain, b[2], "the title has the merge's width to itself");
        g.setMergedCells(null);
        g.refreshLayout();
        g.getCellBounds(1, 0, b);
        assertTrue(b[2] > plain, "unmerged, the text is the column's own again: " + b[2]);
    }

    @FormTest
    void mergingCellsKeepsAWidthTheUserDragged() {
        DataGrid g = show(new DataGrid(people()));
        g.getColumn(1).resizedTo(177);
        g.setMergedCells(new int[][] {{0, 0, 0, 1}});
        g.refreshLayout();
        assertEquals(177, g.getColumn(1).width());
    }
}
