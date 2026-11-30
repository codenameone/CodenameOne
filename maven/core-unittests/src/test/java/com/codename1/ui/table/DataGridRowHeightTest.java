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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Rows of their own height: positions, hit testing and the gutter drag.
class DataGridRowHeightTest extends UITestBase {

    private DataGrid show(DataGrid g) {
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, g);
        form.revalidate();
        g.refreshLayout();
        return g;
    }

    private static DefaultTableModel model() {
        Object[][] d = new Object[20][];
        for (int i = 0; i < d.length; i++) {
            d[i] = new Object[]{"r" + i, Integer.valueOf(i)};
        }
        return new DefaultTableModel(new String[]{"Name", "N"}, d, true);
    }

    private static int[] bounds(DataGrid g, int row) {
        int[] b = new int[4];
        g.getCellBounds(row, 0, b);
        return b;
    }

    private static long tapClock;

    private static void tap(DataGrid g, int x, int y) {
        long now = System.currentTimeMillis();
        while (now - tapClock < 400) {
            Thread.yield();
            now = System.currentTimeMillis();
        }
        g.pointerPressed(g.getAbsoluteX() + x, g.getAbsoluteY() + y);
        g.pointerReleased(g.getAbsoluteX() + x, g.getAbsoluteY() + y);
        tapClock = System.currentTimeMillis();
    }

    @FormTest
    void uniformRowsStayAMultipleOfTheRowHeight() {
        DataGrid g = show(new DataGrid(model()));
        int h = g.getRowHeight();
        int top0 = bounds(g, 0)[1];
        for (int r = 0; r < 5; r++) {
            int[] b = bounds(g, r);
            assertEquals(top0 + r * h, b[1]);
            assertEquals(h, b[3]);
        }
        assertEquals(0f, g.getRowHeightMM(3), 0f);
    }

    @FormTest
    void overriddenRowsMoveTheRowsAfterThem() {
        DataGrid g = show(new DataGrid(model()));
        int h = g.getRowHeight();
        int top0 = bounds(g, 0)[1];
        g.setRowHeightMM(1, 60);
        g.setRowHeightMM(3, 30);
        g.refreshLayout();
        assertEquals(60f, g.getRowHeightMM(1), 0f);
        int h1 = bounds(g, 1)[3];
        int h3 = bounds(g, 3)[3];
        assertTrue(h1 > h3, "a taller override is taller");
        assertEquals(top0 + h, bounds(g, 1)[1]);
        assertEquals(top0 + h + h1, bounds(g, 2)[1]);
        assertEquals(top0 + 2 * h + h1, bounds(g, 3)[1]);
        assertEquals(top0 + 2 * h + h1 + h3, bounds(g, 4)[1]);
        assertEquals(h, bounds(g, 4)[3]);
        g.setRowHeightMM(1, 0);
        g.refreshLayout();
        assertEquals(h, bounds(g, 1)[3]);
        g.clearRowHeights();
        g.refreshLayout();
        assertEquals(top0 + 4 * h, bounds(g, 4)[1]);
    }

    @FormTest
    void aTapLowInATallRowHitsThatRow() {
        DataGrid g = show(new DataGrid(model()));
        g.setRowHeightMM(1, 30);
        g.refreshLayout();
        int[] b = bounds(g, 1);
        // near the bottom of the tall row, where uniform rows would put a later row
        tap(g, b[0] + b[2] / 2, b[1] + b[3] - 3);
        assertEquals(1, g.getSelectedRow());
        int[] c = bounds(g, 2);
        tap(g, c[0] + c[2] / 2, c[1] + c[3] / 2);
        assertEquals(2, g.getSelectedRow());
        Image img = Image.createImage(g.getWidth(), g.getHeight(), 0);
        g.paintComponent(img.getGraphics(), true);
    }

    @FormTest
    void draggingAGutterEdgeResizesTheRow() {
        DataGrid g = show(new DataGrid(model()));
        int[] before = bounds(g, 0);
        g.setRowNumbersVisible(true);
        g.refreshLayout();
        int[] b = bounds(g, 1);
        int gx = before[0] + (b[0] - before[0]) / 2;
        final int[] fired = {-1};
        g.addRowResizeListener(new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
                fired[0] = ((DataGrid) evt.getSource()).getResizedRow();
            }
        });
        int y = b[1] + b[3] - 1;
        int ax = g.getAbsoluteX();
        int ay = g.getAbsoluteY();
        g.pointerPressed(ax + gx, ay + y);
        g.pointerDragged(ax + gx, ay + y + 20);
        g.pointerDragged(ax + gx, ay + y + 40);
        g.pointerReleased(ax + gx, ay + y + 40);
        g.refreshLayout();
        assertEquals(1, fired[0]);
        assertTrue(g.getRowHeightMM(1) > 0);
        assertTrue(bounds(g, 1)[3] > b[3] + 20, "the row grew by the drag");
    }
}
