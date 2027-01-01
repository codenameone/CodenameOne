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
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The zoom: geometry scales, hit testing follows, stored sizes stay unzoomed.
class DataGridZoomTest extends UITestBase {

    private DataGrid show() {
        Object[][] d = new Object[40][];
        for (int i = 0; i < d.length; i++) {
            d[i] = new Object[]{"r" + i, Integer.valueOf(i), "x"};
        }
        DataGrid g = new DataGrid(new DefaultTableModel(new String[]{"Name", "N", "X"}, d, true));
        g.setRowHeightMM(5);
        g.getColumn(0).setWidthMM(20);
        g.getColumn(1).setWidthMM(15);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, g);
        form.revalidate();
        g.refreshLayout();
        return g;
    }

    private static int[] bounds(DataGrid g, int row, int col) {
        int[] b = new int[4];
        g.getCellBounds(row, col, b);
        return b;
    }

    private static void near(int expected, int actual) {
        assertTrue(Math.abs(expected - actual) <= 2, "expected about " + expected + " but was " + actual);
    }

    @FormTest
    void rowTopsAndColumnsDoubleAtZoomTwo() {
        DataGrid g = show();
        int rowStep = bounds(g, 3, 0)[1] - bounds(g, 0, 0)[1];
        int colStep = bounds(g, 0, 1)[0] - bounds(g, 0, 0)[0];
        int h = bounds(g, 0, 0)[3];
        g.setZoom(2f);
        g.scrollTo(0, 0);
        near(rowStep * 2, bounds(g, 3, 0)[1] - bounds(g, 0, 0)[1]);
        near(colStep * 2, bounds(g, 0, 1)[0] - bounds(g, 0, 0)[0]);
        near(h * 2, bounds(g, 0, 0)[3]);
        assertEquals(20f, g.getColumn(0).getWidthMM(), 0f);
    }

    @FormTest
    void aTapMapsToTheSameCellAtBothZooms() {
        DataGrid g = show();
        for (int z = 1; z <= 2; z++) {
            g.setZoom(z);
            g.scrollTo(0, 0);
            int[] b = bounds(g, 2, 1);
            int x = g.getAbsoluteX() + b[0] + b[2] / 2;
            int y = g.getAbsoluteY() + b[1] + b[3] / 2;
            g.pointerPressed(x, y);
            g.pointerReleased(x, y);
            assertEquals(2, g.getSelectedRow(), "zoom " + z);
            long t = System.currentTimeMillis();
            while (System.currentTimeMillis() - t < 450) {
                Thread.yield();
            }
        }
    }

    @FormTest
    void aColumnTheUserDraggedKeepsItsWidthThroughAZoom() {
        DataGrid g = show();
        g.scrollTo(0, 0);
        int[] b = bounds(g, 0, 0);
        int x = b[0] + b[2] - 1;
        int y = b[1] / 2;
        int ax = g.getAbsoluteX();
        int ay = g.getAbsoluteY();
        g.pointerPressed(ax + x, ay + y);
        g.pointerDragged(ax + x + 30, ay + y);
        g.pointerDragged(ax + x + 60, ay + y);
        g.pointerReleased(ax + x + 60, ay + y);
        g.refreshLayout();
        int dragged = bounds(g, 0, 0)[2];
        assertTrue(dragged > b[2] + 40, "the column grew by the drag: " + b[2] + " to " + dragged);
        g.setZoom(2f);
        near(dragged * 2, bounds(g, 0, 0)[2]);
        g.setZoom(1f);
        near(dragged, bounds(g, 0, 0)[2]);
    }

    @FormTest
    void aDragResizeAtZoomTwoStoresUnzoomedMillimetres() {
        DataGrid g = show();
        g.setRowNumbersVisible(true);
        g.setZoom(2f);
        g.scrollTo(0, 0);
        int[] first = bounds(g, 0, 0);
        int[] b = bounds(g, 1, 0);
        int gx = first[0] / 2;
        int y = b[1] + b[3] - 1;
        int ax = g.getAbsoluteX();
        int ay = g.getAbsoluteY();
        g.pointerPressed(ax + gx, ay + y);
        g.pointerDragged(ax + gx, ay + y + 20);
        g.pointerDragged(ax + gx, ay + y + 40);
        g.pointerReleased(ax + gx, ay + y + 40);
        g.refreshLayout();
        int zoomedH = bounds(g, 1, 0)[3];
        assertTrue(zoomedH > b[3] + 20, "the row grew by the drag");
        float ppmm = Display.getInstance().convertToPixels(100f) / 100f;
        float mm = g.getRowHeightMM(1);
        assertEquals(zoomedH / ppmm / 2f, mm, 0.5f);
        g.setZoom(1f);
        assertEquals(mm, g.getRowHeightMM(1), 0f);
        near(zoomedH / 2, bounds(g, 1, 0)[3]);
    }

    @FormTest
    void zoomIsClamped() {
        DataGrid g = show();
        assertEquals(1f, g.getZoom(), 0f);
        g.setZoom(10f);
        assertEquals(4f, g.getZoom(), 0f);
        g.setZoom(0.01f);
        assertEquals(0.25f, g.getZoom(), 0f);
    }
}
