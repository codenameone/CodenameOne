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
package com.codename1.spreadsheet;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Charts on a sheet: undo, listeners, and following rows and columns as they move.
class SheetChartTest {
    @Test
    void addingAndEditingUndoAndTellListeners() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        final List<Sheet> told = new ArrayList<Sheet>();
        book.addChartListener(told::add);
        WorkbookHistory h = book.getHistory();
        SheetChart c = new SheetChart(SheetChart.COLUMN, 0, 0, 4, 2);
        assertEquals(0, c.getRow());
        assertEquals(4, c.getColumn(), "placed two columns right of the data");
        s.addChart(c);
        s.setCharts(java.util.Collections.singletonList(c.withType(SheetChart.PIE).withTitle("Sales")));
        assertEquals(2, told.size());
        assertEquals("Sales", s.getCharts().get(0).getTitle());
        h.undo();
        assertEquals(c, s.getCharts().get(0));
        h.undo();
        assertTrue(s.getCharts().isEmpty(), "the first chart is undone too");
        h.redo();
        assertEquals(c, s.getCharts().get(0));
        assertThrows(IllegalArgumentException.class, () -> new SheetChart(10, 0, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SheetChart(SheetChart.LINE, 3, 0, 1, 1));
    }

    @Test
    void chartsFollowInsertedAndRemovedRowsAndUndoPutsThemBack() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        for (int r = 0; r < 8; r++) {
            s.setCellValue(r, 0, Double.valueOf(r));
        }
        SheetChart c = new SheetChart(SheetChart.LINE, 2, 0, 5, 1).withPlace(3, 4, 10, 5);
        s.addChart(c);
        WorkbookHistory h = book.getHistory();
        s.insertRows(0, 2);
        SheetChart moved = s.getCharts().get(0);
        assertEquals(4, moved.getFirstRow());
        assertEquals(7, moved.getLastRow());
        assertEquals(5, moved.getRow(), "the anchor follows too");
        s.removeRows(5, 2);
        moved = s.getCharts().get(0);
        assertEquals(4, moved.getFirstRow());
        assertEquals(5, moved.getLastRow(), "removed rows drop out of the data");
        s.insertColumns(0, 1);
        assertEquals(1, s.getCharts().get(0).getFirstColumn());
        assertEquals(5, s.getCharts().get(0).getColumn());
        s.removeRows(4, 2);
        assertTrue(s.getCharts().isEmpty(), "a chart whose every row went goes with them");
        h.undo();
        assertEquals(4, s.getCharts().get(0).getFirstRow(), "undo brings it back where it was");
        h.undo();
        h.undo();
        h.undo();
        assertEquals(c, s.getCharts().get(0), "and all the way back");
        h.redo();
        assertEquals(4, s.getCharts().get(0).getFirstRow());
    }
}
