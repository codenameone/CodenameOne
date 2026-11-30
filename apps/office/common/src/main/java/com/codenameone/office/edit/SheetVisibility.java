/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// Hiding and showing rows and columns. A hidden row or column is kept, calculated and saved,
/// and hiding it is a step to undo. Showing again reaches the hidden ones inside the selection,
/// or every hidden one when the selection holds none, since a hidden row cannot be selected.
final class SheetVisibility {
    private final DataGrid grid;

    private SheetVisibility(DataGrid grid) {
        this.grid = grid;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `grid`: the grid that shows the sheet
    static void register(CommandSet set, DataGrid grid) {
        new SheetVisibility(grid).add(set);
    }

    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> grid.getSelectedRow() >= 0 && grid.getSelectedColumn() >= 0;
        String noCell = "Select a cell first";
        set.add(new OfficeCommand("row.hide", "Rows", "Rows", "Hide rows",
                FontImage.MATERIAL_VISIBILITY_OFF, a -> hide(true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("row.unhide", "Rows", "Rows", "Show hidden rows",
                FontImage.MATERIAL_VISIBILITY, a -> show(true))
                .enabledWhen(() -> sheet().hasHiddenRows(), "No row is hidden"));
        set.add(new OfficeCommand("column.hide", "Rows", "Columns", "Hide columns",
                FontImage.MATERIAL_VISIBILITY_OFF, a -> hide(false)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("column.unhide", "Rows", "Columns", "Show hidden columns",
                FontImage.MATERIAL_VISIBILITY, a -> show(false))
                .enabledWhen(() -> lastHiddenColumn() >= 0, "No column is hidden"));
    }

    private int lastHiddenColumn() {
        Sheet s = sheet();
        for (int c = Math.max(s.getColumnCount(), s.getUsedColumnCount()) - 1; c >= 0; c--) {
            if (s.isColumnHidden(c)) {
                return c;
            }
        }
        return -1;
    }

    // the selected rows or columns, keeping at least one of each shown
    private void hide(boolean rows) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        Sheet s = sheet();
        int from = rows ? r[0] : r[1];
        int to = rows ? r[2] : r[3];
        int viewRow = grid.getSelectedRow();
        int viewCol = grid.getSelectedColumn();
        s.getWorkbook().getHistory().beginGroup();
        try {
            for (int i = from; i <= to; i++) {
                if (rows) {
                    s.setRowHidden(i, true);
                } else {
                    s.setColumnHidden(i, true);
                }
            }
        } finally {
            s.getWorkbook().getHistory().endGroup();
        }
        // the selection moves on to what is still shown, as a spreadsheet's does
        if (grid.getSelectedRow() < 0 && grid.getRowCount() > 0 && grid.getColumnCount() > 0) {
            grid.setSelectedCell(Math.max(0, Math.min(viewRow, grid.getRowCount() - 1)),
                    Math.max(0, Math.min(viewCol, grid.getColumnCount() - 1)));
        }
    }

    private void show(boolean rows) {
        Sheet s = sheet();
        int[] r = SheetData.selection(grid);
        int limit = rows ? Math.max(s.getRowCount(), s.getUsedRowCount())
                : Math.max(s.getColumnCount(), s.getUsedColumnCount());
        int from = 0;
        int to = limit - 1;
        if (r.length >= 4) {
            int a = rows ? r[0] : r[1];
            int b = rows ? r[2] : r[3];
            boolean inside = false;
            for (int i = a; i <= b && !inside; i++) {
                inside = rows ? s.isRowHidden(i) : s.isColumnHidden(i);
            }
            if (inside) {
                from = a;
                to = b;
            }
        }
        s.getWorkbook().getHistory().beginGroup();
        try {
            for (int i = from; i <= to; i++) {
                if (rows) {
                    s.setRowHidden(i, false);
                } else {
                    s.setColumnHidden(i, false);
                }
            }
        } finally {
            s.getWorkbook().getHistory().endGroup();
        }
    }
}
