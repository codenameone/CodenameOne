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
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridFilter;
import com.codename1.ui.table.GridRow;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The data commands of a sheet: sorting, filtering and removing duplicate rows, and the one
/// place that turns a row of the grid into a row of the sheet.
///
/// A grid row is not a sheet row once a filter hides rows (or the sheet takes its column names
/// from its first row): every command that reads the selection goes through `sheetRow`.
///
/// Sorting changes the sheet, as Excel and Sheets do, so it is undone in one step and reaches
/// everyone editing it. A filter only changes what this person sees, like a filter view in
/// Sheets: it is not saved and not shared, and the rows above the frozen line always show.
public final class SheetData {
    private final DataGrid grid;
    private Object filterValue;
    private int filterColumn = -1;

    // the sheet the grid shows now: a sheet tab changes it under the commands
    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private SheetData(DataGrid grid) {
        this.grid = grid;
    }

    /// The sheet row a grid row shows.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    ///
    /// - `viewRow`: a row of the grid, or -1
    ///
    /// #### Returns
    ///
    /// the row of the sheet, or -1 for none
    public static int sheetRow(DataGrid grid, int viewRow) {
        if (viewRow < 0) {
            return -1;
        }
        int model = grid.getModelRow(viewRow);
        if (model < 0) {
            return -1;
        }
        Object m = grid.getTableModel();
        return m instanceof Sheet && ((Sheet) m).isHeaderRow() ? model + 1 : model;
    }

    /// The grid row showing a sheet row, or -1 when it is hidden.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    ///
    /// - `sheetRow`: a row of the sheet
    ///
    /// #### Returns
    ///
    /// the row of the grid, or -1
    public static int viewRow(DataGrid grid, int sheetRow) {
        Object m = grid.getTableModel();
        int model = m instanceof Sheet && ((Sheet) m).isHeaderRow() ? sheetRow - 1 : sheetRow;
        return model < 0 ? -1 : grid.getViewRow(model);
    }

    /// The sheet column a visible column of the grid shows.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `visible`: the column's place among the shown columns
    ///
    /// #### Returns
    ///
    /// the sheet column, or -1
    public static int sheetColumn(DataGrid grid, int visible) {
        if (visible < 0) {
            return -1;
        }
        int shown = 0;
        for (com.codename1.ui.table.GridColumn c : grid.getColumns()) {
            if (c.isVisible()) {
                if (shown == visible) {
                    return c.getModelColumn();
                }
                shown++;
            }
        }
        return -1;
    }

    /// The sheet a grid shows.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    ///
    /// #### Returns
    ///
    /// the sheet, or null when the grid shows something else
    public static Sheet sheetOf(DataGrid grid) {
        Object m = grid.getTableModel();
        return m instanceof Sheet ? (Sheet) m : null;
    }

    /// Where a sheet column shows in the grid.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `column`: the sheet column
    ///
    /// #### Returns
    ///
    /// its place among the shown columns, or -1 when it is hidden
    public static int visibleColumn(DataGrid grid, int column) {
        int shown = 0;
        for (com.codename1.ui.table.GridColumn c : grid.getColumns()) {
            if (!c.isVisible()) {
                continue;
            }
            if (c.getModelColumn() == column) {
                return shown;
            }
            shown++;
        }
        return -1;
    }

    /// The selected cells as sheet rows and columns: the rectangle of a cell range, or the
    /// cell the keyboard is on.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    ///
    /// #### Returns
    ///
    /// the top row, left column, bottom row and right column, or an empty array when nothing is
    /// selected
    public static int[] selection(DataGrid grid) {
        int[] cols = grid.getSelectedColumnRange();
        int lead = selectedRow(grid);
        if (cols == null || lead < 0) {
            return new int[0];
        }
        int top = lead;
        int bottom = lead;
        int[] rows = grid.getSelectedRows();
        if (rows != null) {
            for (int v : rows) {
                int r = sheetRow(grid, v);
                if (r >= 0) {
                    top = Math.min(top, r);
                    bottom = Math.max(bottom, r);
                }
            }
        }
        int left = sheetColumn(grid, cols[0]);
        int right = sheetColumn(grid, cols[1]);
        if (left < 0 || right < 0) {
            return new int[0];
        }
        return new int[] {top, Math.min(left, right), bottom, Math.max(left, right)};
    }

    /// The sheet row of the selected cell, or -1.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    ///
    /// #### Returns
    ///
    /// the row, or -1 when nothing is selected
    public static int selectedRow(DataGrid grid) {
        return sheetRow(grid, grid.getSelectedRow());
    }

    /// Adds the data commands to `set`.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `grid`: the grid showing the sheet
    ///
    public static void register(CommandSet set, DataGrid grid) {
        new SheetData(grid).add(set);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> selectedRow(grid) >= 0 && grid.getSelectedColumn() >= 0;
        String noCell = "Select a cell in the column to sort or filter by";
        set.add(new OfficeCommand("data.sortAsc", "Data", "Sort", "Sort sheet A to Z",
                FontImage.MATERIAL_ARROW_UPWARD, a -> sort(true, false)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.sortDesc", "Data", "Sort", "Sort sheet Z to A",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> sort(false, false)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.sortRange", "Data", "Sort", "Sort selected rows A to Z",
                FontImage.MATERIAL_SORT, a -> sort(true, true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.filter", "Data", "Filter", "Show only rows like this cell",
                FontImage.MATERIAL_FILTER_LIST, a -> filter()).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.clearFilter", "Data", "Filter", "Show all rows",
                FontImage.MATERIAL_FILTER_LIST_OFF, a -> clearFilter())
                .enabledWhen(() -> grid.getFilter() != null, "No filter is on"));
        set.add(new OfficeCommand("data.removeDuplicates", "Data", "Clean up", "Remove duplicate rows",
                FontImage.MATERIAL_DELETE_SWEEP, a -> removeDuplicates()));
        set.add(new OfficeCommand("data.splitText", "Data", "Clean up", "Split text to columns",
                FontImage.MATERIAL_VERTICAL_SPLIT, a -> chooseSplit())
                .arg("comma, semicolon, space, tab or any character", this::splitArg)
                .keywords("text to columns delimiter csv separate").enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.merge", "Cell", "Merge", "Merge cells",
                FontImage.MATERIAL_CALL_MERGE, a -> merge())
                .enabledWhen(() -> {
                    int[] r = selection(grid);
                    return r.length == 4 && (r[0] != r[2] || r[1] != r[3]);
                }, "Select two or more cells to merge"));
        set.add(new OfficeCommand("cell.unmerge", "Cell", "Merge", "Unmerge cells",
                FontImage.MATERIAL_CALL_SPLIT, a -> unmerge())
                .enabledWhen(() -> mergeAtLead() >= 0, "The selected cell is not merged"));
    }

    // merges the selected rectangle; merges it overlaps are taken apart first, as one step
    private void merge() {
        int[] r = selection(grid);
        if (r.length < 4 || r[0] == r[2] && r[1] == r[3]) {
            return;
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int i = sheet().getMergedRegionCount() - 1; i >= 0; i--) {
                int[] m = sheet().getMergedRegion(i);
                if (m[0] <= r[2] && m[2] >= r[0] && m[1] <= r[3] && m[3] >= r[1]) {
                    sheet().removeMergedRegion(i);
                }
            }
            sheet().addMergedRegion(r[0], r[1], r[2], r[3]);
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.setSelectedCell(viewRow(grid, r[0]), grid.getSelectedColumnRange()[0]);
    }

    private int mergeAtLead() {
        int row = selectedRow(grid);
        int col = sheetColumn(grid, grid.getSelectedColumn());
        return row < 0 || col < 0 ? -1 : sheet().findMergedRegion(row, col);
    }

    private void unmerge() {
        int i = mergeAtLead();
        if (i >= 0) {
            sheet().removeMergedRegion(i);
        }
    }

    /// The first row that sorts: the frozen rows are the column names and stay put, and so
    /// does a header row (a sheet made from a table model names its columns in row 0 without
    /// freezing it).
    private int firstDataRow() {
        int frozen = sheet().getFrozenRows();
        return sheet().isHeaderRow() ? Math.max(1, frozen) : frozen;
    }

    private void sort(boolean ascending, boolean selectionOnly) {
        int c = grid.getSelectedColumn();
        int first = firstDataRow();
        int last = sheet().getUsedRowCount() - 1;
        if (selectionOnly) {
            int[] sel = grid.getSelectedRows();
            if (sel == null || sel.length < 2) {
                Ask.tell("Sort", "Select the rows to sort first: drag over them, or shift-click the last one.");
                return;
            }
            first = Integer.MAX_VALUE;
            last = -1;
            for (int v : sel) {
                int r = sheetRow(grid, v);
                if (r >= 0) {
                    first = Math.min(first, r);
                    last = Math.max(last, r);
                }
            }
            if (last - first + 1 != sel.length) {
                Ask.tell("Sort", "The selected rows are not next to each other, so they cannot be sorted together.");
                return;
            }
        }
        if (last - first < 1) {
            Ask.tell("Sort", "There is nothing to sort below the frozen rows.");
            return;
        }
        sheet().sortRows(first, last, c, ascending);
        grid.repaint();
    }

    private void filter() {
        int r = selectedRow(grid);
        int c = grid.getSelectedColumn();
        filterValue = sheet().getCellValue(r, c);
        filterColumn = c;
        final int frozen = firstDataRow();
        final boolean header = sheet().isHeaderRow();
        grid.setFilter(new GridFilter() {
            @Override
            public boolean accept(GridRow row) {
                int sr = row.getModelRow() + (header ? 1 : 0);
                // the names above the frozen line, and the empty rows past the data, which
                // a filter of the data does not reach, as in Excel
                if (sr < frozen || sr >= sheet().getUsedRowCount()) {
                    return true;
                }
                Object v = sheet().getCellValue(sr, filterColumn);
                return filterValue == null ? v == null || "".equals(v) : filterValue.equals(v);
            }
        });
    }

    private void clearFilter() {
        filterValue = null;
        filterColumn = -1;
        grid.setFilter(null);
    }

    /// Removes every row that repeats an earlier row cell for cell, below the frozen rows, as
    /// one step to undo; says how many went.
    private void removeDuplicates() {
        int cols = sheet().getUsedColumnCount();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        int removed = 0;
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            int r = firstDataRow();
            while (r < sheet().getUsedRowCount()) {
                StringBuilder key = new StringBuilder();
                boolean empty = true;
                for (int c = 0; c < cols; c++) {
                    Object v = sheet().getCellValue(r, c);
                    if (v != null && !"".equals(v)) {
                        empty = false;
                    }
                    // the class keeps the number 1 apart from the text "1"
                    key.append(v == null ? "" : v.getClass().getName()).append('\u0001')
                            .append(v == null ? "" : v.toString()).append('\u0002');
                }
                if (!empty && !seen.add(key.toString())) {
                    sheet().removeRows(r, 1);
                    removed++;
                } else {
                    r++;
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
        Ask.tell("Remove duplicates", removed == 0 ? "No row repeats another."
                : removed == 1 ? "Removed 1 duplicate row." : "Removed " + removed + " duplicate rows.");
    }

    private static final String[] SPLIT_NAMES = {"Comma", "Semicolon", "Space", "Tab"};
    private static final char[] SPLIT_CHARS = {',', ';', ' ', '\t'};

    // One dialog: what each separator would do to the selected cells (how many cells split,
    // into how many columns, the first one's pieces and how many filled cells to the right it
    // replaces), so the choice is made on a preview; "Other character" asks for any one.
    private void chooseSplit() {
        String[] labels = new String[SPLIT_NAMES.length + 1];
        System.arraycopy(SPLIT_NAMES, 0, labels, 0, SPLIT_NAMES.length);
        labels[SPLIT_NAMES.length] = "Other character";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < SPLIT_NAMES.length; i++) {
            b.append(SPLIT_NAMES[i]).append(": ").append(splitPreview(SPLIT_CHARS[i])).append('\n');
        }
        int pick = Ask.pick("Split text to columns", b.toString().trim(), labels);
        if (pick < 0) {
            return;
        }
        char sep;
        if (pick < SPLIT_NAMES.length) {
            sep = SPLIT_CHARS[pick];
        } else {
            String v = Ask.value("Split text by", "One character", "");
            if (v == null || v.length() == 0) {
                return;
            }
            if (v.length() != 1) {
                Ask.tell("Split text to columns", "A separator is a single character.");
                return;
            }
            sep = v.charAt(0);
        }
        String problem = split(sep);
        if (problem != null) {
            Ask.tell("Split text to columns", problem);
        }
    }

    /// What splitting by a separator would do, in words, without doing it.
    ///
    /// #### Parameters
    ///
    /// - `sep`: the separator
    ///
    /// #### Returns
    ///
    /// the preview
    String splitPreview(char sep) {
        int[] span = splitRows();
        if (span.length == 0) {
            return "no cell selected";
        }
        int col = span[0];
        int cells = 0;
        int widest = 0;
        int replaced = 0;
        String first = null;
        for (int row = span[1]; row <= span[2]; row++) {
            if (sheet().getCellFormula(row, col) != null) {
                continue;
            }
            Object v = sheet().getCellValue(row, col);
            if (!(v instanceof String) || ((String) v).indexOf(sep) < 0) {
                continue;
            }
            String text = (String) v;
            int pieces = 1;
            for (int k = 0; k < text.length(); k++) {
                if (text.charAt(k) == sep) {
                    pieces++;
                }
            }
            for (int c = col + 1; c < col + pieces; c++) {
                String t = sheet().getCellText(row, c);
                if (t != null && t.length() > 0) {
                    replaced++;
                }
            }
            if (first == null) {
                StringBuilder b = new StringBuilder();
                int at = 0;
                while (true) {
                    int next = text.indexOf(sep, at);
                    if (b.length() > 0) {
                        b.append(" | ");
                    }
                    b.append((next < 0 ? text.substring(at) : text.substring(at, next)).trim());
                    if (next < 0) {
                        break;
                    }
                    at = next + 1;
                }
                first = b.toString();
            }
            widest = Math.max(widest, pieces);
            cells++;
        }
        if (cells == 0) {
            return "nothing to split";
        }
        return cells + (cells == 1 ? " cell" : " cells") + " into up to " + widest + " columns, first: "
                + first + (replaced == 0 ? "" : "; replaces " + replaced
                + (replaced == 1 ? " filled cell" : " filled cells") + " to the right");
    }

    // the column and first and last row a split reads: the selected rows, or the whole column
    // under the frozen rows when one cell is selected
    private int[] splitRows() {
        int[] r = selection(grid);
        if (r.length < 4) {
            return new int[0];
        }
        int from = r[0];
        int to = r[2];
        if (from == to && r[1] == r[3]) {
            from = firstDataRow();
            to = sheet().getUsedRowCount() - 1;
        }
        return new int[] {r[1], from, to};
    }

    private String splitArg(String v) {
        if (v == null || v.length() == 0) {
            return "Name a separator";
        }
        for (int i = 0; i < SPLIT_NAMES.length; i++) {
            if (SPLIT_NAMES[i].equalsIgnoreCase(v.trim())) {
                return split(SPLIT_CHARS[i]);
            }
        }
        if (v.length() != 1) {
            return "A separator is comma, semicolon, space, tab or a single character";
        }
        return split(v.charAt(0));
    }

    // Splits the text of the lead's column, in the selected rows (or the whole column when one
    // cell is selected), into the columns to its right, read as typing each piece would read it.
    // Cells to the right are overwritten, in one step to undo.
    private String split(char sep) {
        int[] span = splitRows();
        if (span.length == 0) {
            return "Select the cells to split";
        }
        int col = span[0];
        int from = span[1];
        int to = span[2];
        int pieces = 0;
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int row = from; row <= to; row++) {
                if (sheet().getCellFormula(row, col) != null) {
                    continue;
                }
                Object v = sheet().getCellValue(row, col);
                if (!(v instanceof String) || ((String) v).indexOf(sep) < 0) {
                    continue;
                }
                String text = (String) v;
                int at = 0;
                int c = col;
                while (true) {
                    int next = text.indexOf(sep, at);
                    String piece = (next < 0 ? text.substring(at) : text.substring(at, next)).trim();
                    sheet().setCellInput(row, c, piece);
                    c++;
                    if (next < 0) {
                        break;
                    }
                    at = next + 1;
                }
                pieces++;
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
        return pieces == 0 ? "No selected cell holds that separator" : null;
    }
}
