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
package com.codenameone.office.ui;

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetTable;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Container;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class SheetAppViewsTest {
    private static SheetTable tasks() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Tasks");
        Object[][] rows = {
            {"Title", "Due", "Status"},
            {"Spec", "2026-12-01", "Open"},
            {"Review", "2026-12-02", "Doing"},
            {"Ship", "2026-12-01", "Open"},
            {"Later", "2027-01-05", "Open"},
        };
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < rows[r].length; c++) {
                s.setCellValue(r, c, rows[r][c]);
            }
        }
        SheetTable t = new SheetTable("Tasks", s, 0, 0);
        t.addColumn(new SheetTable.Column("Title", SheetTable.TEXT));
        t.addColumn(new SheetTable.Column("Due", SheetTable.TEXT));
        t.addColumn(new SheetTable.Column("Status", SheetTable.CHOICE).choices("Open", "Doing", "Done"));
        return t;
    }

    @Test
    public void boardLanesAndMovingACardWritesTheCell() {
        SheetTable t = tasks();
        SheetAppViews v = new SheetAppViews(t, null, null);
        Map<String, List<Integer>> lanes = v.lanes("Status");
        assertEquals(Arrays.asList("Open", "Doing", "Done"), Arrays.asList(lanes.keySet().toArray()));
        assertEquals(Arrays.asList(Integer.valueOf(0), Integer.valueOf(2), Integer.valueOf(3)), lanes.get("Open"));
        assertTrue(lanes.get("Done").isEmpty());
        assertNull(v.move(0, "Status", "Done"));
        assertEquals("Done", t.getSheet().getCellValue(1, 2));
        assertEquals(Arrays.asList(Integer.valueOf(0)), v.lanes("Status").get("Done"));
        assertNotNull(v.move(1, "Status", "Nowhere"));
        assertEquals("Doing", t.getSheet().getCellValue(2, 2));
        Container board = v.createBoard("Status", "Title");
        assertEquals(3, board.getComponentCount());
    }

    @Test
    public void calendarPlacesRecordsOnTheirDays() {
        int[] grid = SheetAppViews.monthGrid(2026, 12);
        // 1 December 2026 is a Tuesday
        assertEquals(0, grid[0]);
        assertEquals(1, grid[1]);
        assertEquals(31, grid[31]);
        assertEquals(0, grid[32]);
        assertEquals(29, SheetAppViews.daysIn(2028, 2));
        SheetAppViews v = new SheetAppViews(tasks(), null, null);
        Map<Integer, List<Integer>> days = v.month("Due", 2026, 12);
        assertEquals(Arrays.asList(Integer.valueOf(0), Integer.valueOf(2)), days.get(Integer.valueOf(1)));
        assertEquals(Arrays.asList(Integer.valueOf(1)), days.get(Integer.valueOf(2)));
        assertEquals(2, days.size());
        assertEquals(49, v.createCalendar("Due", "Title", 2026, 12).getComponentCount());
    }

    @Test
    public void appSwitchesBetweenTheViewsAndOpensOnTheDefault() {
        SheetTable t = tasks();
        // no date column: form, list and board
        assertEquals(Arrays.asList("form", "list", "board"), SheetAppForm.views(t));
        assertEquals("form", SheetAppForm.initialView(t));
        t.defaultView("calendar");
        assertEquals("form", SheetAppForm.initialView(t), "calendar needs a date column");
        t.defaultView("board");
        SheetAppForm app = new SheetAppForm(t, null, null);
        Container root = app.createApp();
        assertEquals("board", app.getView());
        Container switcher = (Container) root.getComponentAt(0);
        assertEquals(3, switcher.getComponentCount());
        assertEquals("view-list", switcher.getComponentAt(1).getName());
        app.show(root, "list");
        assertEquals("list", app.getView());
        assertEquals(2, root.getComponentCount());
    }
}
