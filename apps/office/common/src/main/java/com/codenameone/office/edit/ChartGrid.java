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

import com.codename1.charts.ChartComponent;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.SheetChartListener;
import com.codename1.spreadsheet.SheetLayoutListener;
import com.codename1.spreadsheet.WorkbookListener;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Graphics;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridColumn;
import com.codename1.ui.table.GridFilter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/// A sheet's grid with its charts drawn over the cells they are anchored to, scrolling with
/// them. A tap on a chart selects it (outlined); a tap anywhere else is the grid's.
public class ChartGrid extends DataGrid {
    private Sheet sheet;
    // the cells with a comment or a link, found again after an edit
    private int[] notes;
    // {view row, sheet row, column} of each such cell shown, and the order it was found in
    private int[] noteViews;
    private int noteOrder = -1;
    private final List<ChartComponent> pictures = new ArrayList<ChartComponent>();
    private List<SheetChart> drawn = new ArrayList<SheetChart>();
    private boolean stale = true;
    private int selected = -1;
    private final int[] cell = new int[4];
    private final int[] corner = new int[4];

    /// A grid over `sheet` that draws its charts.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    public ChartGrid(Sheet sheet) {
        super(sheet);
        // a spreadsheet selects rectangles of cells, not rows
        setSelectionMode(SelectionMode.CELL_RANGE);
        this.sheet = sheet;
        useSheetColumns();
        showView();
        final SheetChartListener charts = s -> changed(s);
        final WorkbookListener cells = new WorkbookListener() {
            @Override
            public void cellEdited(Sheet s, int row, int column) {
                if (s == ChartGrid.this.sheet && column >= getColumns().size()) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    // a paste or a script wrote past the columns shown: add the new ones, keeping
                    // the shown columns (and the sort and filter that belong to them)
                    growColumns();
                }
                changed(s);
            }

            @Override
            public void structureChanged(Sheet s, boolean rows, int at, int delta) {
                if (!rows && s == ChartGrid.this.sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    useSheetColumns();
                }
                if (s == ChartGrid.this.sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    // merges move with the rows and columns
                    showMerges();
                }
                changed(s);
            }
        };
        final SheetLayoutListener widths = new SheetLayoutListener() {
            @Override
            public void columnWidthChanged(Sheet s, int column) {
                if (s == ChartGrid.this.sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    widthChanged(column);
                }
            }

            @Override
            public void mergesChanged(Sheet s) {
                if (s == ChartGrid.this.sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    showMerges();
                }
            }

            @Override
            public void visibilityChanged(Sheet s) {
                if (s == ChartGrid.this.sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    showHidden();
                }
            }

            @Override
            public void sheetsChanged(Workbook workbook) {
                // the editor that shows this grid keeps its sheet tabs
            }
        };
        sheet.getWorkbook().addChartListener(charts);
        sheet.getWorkbook().addWorkbookListener(cells);
        sheet.getWorkbook().addLayoutListener(widths);
        showMerges();
    }

    /// The sheet shown.
    ///
    /// #### Returns
    ///
    /// the sheet
    public Sheet getSheet() {
        return sheet;
    }

    /// Shows another sheet of the same workbook, as a sheet tab does: its columns, widths,
    /// frozen columns, merges and charts, with the first cell selected. A sort or filter of the
    /// sheet left is dropped, as it belongs to that sheet's rows.
    ///
    /// #### Parameters
    ///
    /// - `s`: a sheet of the workbook the grid was made for
    public void setSheet(Sheet s) {
        if (s == sheet || s.getWorkbook() != sheet.getWorkbook()) { //NOPMD CompareObjectsWithEquals - identity
            return;
        }
        userFilter = null;
        sheet = s;
        selected = -1;
        stale = true;
        setModel(s);
        useSheetColumns();
        showFrozen(this, s);
        showHidden();
        showView();
        showMerges();
        if (getRowCount() > 0) {
            setSelectedCell(0, 0);
        }
        repaint();
    }

    /// Hands the sheet's merges to the grid in its own rows and columns. A merge whose rows a
    /// filter or a sort split up is shown as its separate cells, as a spreadsheet does.
    /// Shows the sheet as its view settings say: grid lines or none, formulas or results.
    final void showView() {
        boolean lines = sheet.isGridLinesShown();
        setGridLines(lines, lines);
        repaint();
    }

    final void showMerges() {
        List<int[]> out = new ArrayList<int[]>();
        List<GridColumn> cols = getColumns();
        for (int i = 0; i < sheet.getMergedRegionCount(); i++) {
            int[] m = sheet.getMergedRegion(i);
            int top = SheetData.viewRow(this, m[0]);
            int bottom = SheetData.viewRow(this, m[2]);
            int left = visibleIndex(cols, m[1]);
            int right = visibleIndex(cols, m[3]);
            if (top < 0 || bottom - top != m[2] - m[0] || left < 0 || right - left != m[3] - m[1]) {
                continue;
            }
            out.add(new int[] {top, left, bottom, right});
        }
        setMergedCells(out.toArray(new int[out.size()][]));
    }

    // the column's place among the shown ones, which is how the grid counts
    private static int visibleIndex(List<GridColumn> cols, int modelColumn) {
        int shown = 0;
        for (GridColumn c : cols) {
            if (!c.isVisible()) {
                continue;
            }
            if (c.getModelColumn() == modelColumn) {
                return shown;
            }
            shown++;
        }
        return -1;
    }

    /// A width that changed under the grid -- undo, a co-editor, a script --
    /// moves the one column, in place: rebuilding the columns would end an
    /// edit the user has open in another cell.
    private void widthChanged(int column) {
        float mm = sheet.getColumnWidthMM(column);
        for (GridColumn c : getColumns()) {
            if (c.getModelColumn() == column) {
                if (Math.abs(c.getWidthMM() - mm) > 0.01f) {
                    c.setWidthMM(mm);
                    refreshColumns();
                }
                return;
            }
        }
    }

    /// Shows the sheet's own columns: they paint each cell in its own style
    /// and number format, edit it as a spreadsheet does and keep the widths
    /// the file gave them. The letters are centred over the cells.
    private void growColumns() {
        GridColumn[] cols = sheet.createColumns();
        for (int i = getColumns().size(); i < cols.length; i++) {
            cols[i].setHeaderAlignment(Component.CENTER);
            addColumn(cols[i]);
        }
        showMerges();
    }

    // the filter a command set; the grid's own also leaves out the rows the sheet hides
    private GridFilter userFilter;

    /// The filter a command set, which the rows the sheet hides are not part of.
    @Override
    public GridFilter getFilter() {
        return userFilter;
    }

    /// Shows only the rows `filter` accepts and the sheet does not hide.
    @Override
    public void setFilter(GridFilter filter) {
        userFilter = filter;
        applyFilter();
    }

    private void applyFilter() {
        if (sheet == null || !sheet.hasHiddenRows()) {
            super.setFilter(userFilter);
            return;
        }
        final boolean header = sheet.isHeaderRow();
        super.setFilter(row -> {
            if (sheet.isRowHidden(row.getModelRow() + (header ? 1 : 0))) {
                return false;
            }
            return userFilter == null || userFilter.accept(row);
        });
    }

    /// Shows the sheet's hidden rows and columns as hidden.
    void showHidden() {
        boolean changed = false;
        for (int i = 0; i < getColumnCount(); i++) {
            GridColumn c = getColumn(i);
            boolean shown = c.getModelColumn() < 0 || !sheet.isColumnHidden(c.getModelColumn());
            if (c.isVisible() != shown) {
                c.setVisible(shown);
                changed = true;
            }
        }
        if (changed) {
            refreshColumns();
        }
        applyFilter();
        showRowHeights();
        repaint();
    }

    // the sheet's row heights on the rows shown, which a filter or hidden rows renumber
    private void showRowHeights() {
        noteViews = null;
        clearRowHeights();
        int header = (sheet.isHeaderRow() ? 1 : 0);
        for (int r = 0; r < getRowCount(); r++) {
            int model = getModelRow(r) - header;
            double pt = model < 0 ? 0 : sheet.getRowHeight(model);
            if (pt > 0) {
                setRowHeightMM(r, (float) (pt * 25.4 / 72));
            }
        }
    }

    /// A height the user drags is the sheet's, in points, saved with the file.
    @Override
    protected void rowResized(int row) {
        int model = getModelRow(row) - (sheet.isHeaderRow() ? 1 : 0);
        if (model >= 0) {
            float mm = getRowHeightMM(row);
            sheet.setRowHeight(model, Math.min(409, Math.round(mm * 72 / 25.4 * 4) / 4.0));
        }
    }

    private void useSheetColumns() {
        GridColumn[] cols = sheet.createColumns();
        for (GridColumn c : cols) {
            c.setHeaderAlignment(Component.CENTER);
        }
        setColumns(cols);
    }

    /// A width the user drags is the sheet's: it is saved with the file and
    /// survives a column inserted or removed.
    @Override
    protected void columnResized(GridColumn column) {
        sheet.setColumnWidthMM(column.getModelColumn(), column.getWidthMM());
    }

    private void changed(Sheet s) {
        if (s == sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
            stale = true;
            notes = null;
            if (selected >= sheet.getCharts().size()) {
                selected = -1;
            }
            repaint();
        }
    }

    /// The index of the selected chart in `Sheet.getCharts`.
    ///
    /// #### Returns
    ///
    /// the index, or -1 when no chart is selected
    public int getSelectedChart() {
        return selected;
    }

    /// Selects a chart, or none with -1.
    ///
    /// #### Parameters
    ///
    /// - `index`: the chart's index in `Sheet.getCharts`
    public void selectChart(int index) {
        selected = index;
        repaint();
    }

    /// Where a chart is drawn now, in this component's coordinates: x, y, width, height into
    /// `out`. Answers false when it is not on screen (its anchor row is filtered out).
    ///
    /// #### Parameters
    ///
    /// - `chart`: the chart
    ///
    /// - `out`: four ints
    ///
    /// #### Returns
    ///
    /// whether it is placed
    public boolean getChartBounds(SheetChart chart, int[] out) {
        int top = SheetData.viewRow(this, chart.getRow());
        int columns = getVisibleColumns().length;
        if (top < 0 || chart.getColumn() >= columns) {
            return false;
        }
        getCellBounds(top, chart.getColumn(), cell);
        int lastColumn = Math.min(columns - 1, chart.getColumn() + chart.getColumns() - 1);
        getCellBounds(top, lastColumn, corner);
        out[0] = cell[0];
        out[1] = cell[1];
        out[2] = Math.max(cell[2], corner[0] + corner[2] - cell[0]);
        out[3] = Math.max(cell[3], cell[3] * chart.getRows());
        return true;
    }

    private void rebuildPictures() {
        if (!stale) {
            return;
        }
        stale = false;
        drawn = sheet.getCharts();
        pictures.clear();
        Style look = chartStyle();
        for (SheetChart c : drawn) {
            pictures.add(SheetCharts.picture(sheet, c, look.getFgColor(), look.getBgColor()));
        }
    }

    // the theme's chart surface; asked for at each use, so a theme switch shows at once
    private Style chartStyle() {
        return getUIManager().getComponentStyle("SheetChart");
    }

    @Override
    protected void paintOverlay(Graphics g, int x, int y) {
        super.paintOverlay(g, x, y);
        rebuildPictures();
        int cx = g.getClipX();
        int cy = g.getClipY();
        int cw = g.getClipWidth();
        int ch = g.getClipHeight();
        // the charts sit under the headers, as the cells do
        g.clipRect(x + getBodyX(), y + getHeaderHeight(), getBodyWidth(), getBodyHeight());
        int[] b = new int[4];
        for (int i = 0; i < drawn.size(); i++) {
            if (!getChartBounds(drawn.get(i), b)) {
                continue;
            }
            int px = x + b[0];
            int py = y + b[1];
            int color = g.getColor();
            int alpha = g.getAlpha();
            Style look = chartStyle();
            g.setColor(look.getBgColor());
            g.setAlpha(255);
            g.fillRect(px, py, b[2], b[3]);
            ChartComponent p = pictures.get(i);
            p.setX(px);
            p.setY(py);
            p.setWidth(b[2]);
            p.setHeight(b[3]);
            // the picture is held to its cell rectangle: the chart component painted a band
            // of its background below it, over the rows under the chart
            int kx = g.getClipX();
            int ky = g.getClipY();
            int kw = g.getClipWidth();
            int kh = g.getClipHeight();
            g.clipRect(px, py, b[2], b[3]);
            p.paint(g);
            g.setClip(kx, ky, kw, kh);
            g.setColor(i == selected ? accent() : look.getFgColor());
            if (i != selected) {
                g.setAlpha(48);
            }
            g.drawRect(px, py, b[2] - 1, b[3] - 1);
            g.setAlpha(255);
            if (i == selected) {
                g.drawRect(px + 1, py + 1, b[2] - 3, b[3] - 3);
            }
            g.setColor(color);
            g.setAlpha(alpha);
        }
        paintNotes(g, x, y, b);
        paintLeadCell(g, x, y, b);
        g.setClip(cx, cy, cw, ch);
    }

    // The cell the keyboard is on, ringed in the accent as a spreadsheet does: the grid
    // selects whole rows, and the tint alone did not say which cell of the row a typed
    // value lands in. Not while a chart is selected, which is then what an edit acts on.
    // A comment is a small triangle in the cell's top right corner, a link a line under it,
    // as spreadsheets show them
    private void paintNotes(Graphics g, int x, int y, int[] b) {
        if (notes == null) {
            notes = sheet.getAnnotatedCells();
            noteViews = null;
        }
        if (notes.length == 0) {
            return;
        }
        if (noteViews == null || noteOrder != getRowCount() || reordered()) {
            noteViews = noteViews();
            noteOrder = getRowCount();
        }
        int color = g.getColor();
        int size = Math.max(4, Display.getInstance().convertToPixels(1.4f));
        for (int i = 0; i < noteViews.length; i += 3) {
            int row = noteViews[i + 1];
            int column = noteViews[i + 2];
            getCellBounds(noteViews[i], column, b);
            if (b[2] <= 0 || b[3] <= 0) {
                continue;
            }
            int px = x + b[0];
            int py = y + b[1];
            if (sheet.getCellComment(row, column) != null) {
                g.setColor(0xd32f2f);
                g.fillTriangle(px + b[2] - size, py, px + b[2] - 1, py, px + b[2] - 1, py + size - 1);
            }
            if (sheet.getCellLink(row, column) != null) {
                g.setColor(accent());
                g.fillRect(px + 2, py + b[3] - 3, b[2] - 4, 1);
            }
        }
        g.setColor(color);
    }

    // a sort moved a marked row to another place since the rows were found
    private boolean reordered() {
        int head = sheet.isHeaderRow() ? 1 : 0;
        for (int i = 0; i < noteViews.length; i += 3) {
            if (noteViews[i] >= getRowCount() || getModelRow(noteViews[i]) - head != noteViews[i + 1]) {
                return true;
            }
        }
        return false;
    }

    // the rows shown that hold a marked cell; a sort, a filter or hidden rows renumber them
    private int[] noteViews() {
        HashMap<Integer, Integer> first = new HashMap<Integer, Integer>();
        for (int i = notes.length - 2; i >= 0; i -= 2) {
            first.put(Integer.valueOf(notes[i]), Integer.valueOf(i));
        }
        int head = sheet.isHeaderRow() ? 1 : 0;
        int[] out = new int[notes.length / 2 * 3];
        int n = 0;
        for (int r = 0; r < getRowCount(); r++) {
            int model = getModelRow(r) - head;
            Integer at = first.get(Integer.valueOf(model));
            if (at == null || sheet.isRowHidden(model)) {
                continue;
            }
            for (int i = at.intValue(); i < notes.length && notes[i] == model && n + 3 <= out.length; i += 2) {
                out[n++] = r;
                out[n++] = model;
                out[n++] = notes[i + 1];
            }
        }
        int[] exact = new int[n];
        System.arraycopy(out, 0, exact, 0, n);
        return exact;
    }

    private void paintLeadCell(Graphics g, int x, int y, int[] b) {
        int row = getSelectedRow();
        int column = getSelectedColumn();
        if (selected >= 0 || row < 0 || column < 0) {
            return;
        }
        getCellBounds(row, column, b);
        if (b[2] <= 0 || b[3] <= 0) {
            return;
        }
        int color = g.getColor();
        g.setColor(accent());
        g.drawRect(x + b[0], y + b[1], b[2] - 1, b[3] - 1);
        g.drawRect(x + b[0] + 1, y + b[1] + 1, b[2] - 3, b[3] - 3);
        g.setColor(color);
    }

    // the selection colour the grid's own selected header uses
    private int accent() {
        return getUIManager().getComponentSelectedStyle("DataGridHeader").getFgColor();
    }

    /// How many columns from the first fit across the grid's body as it is laid out now,
    /// at least 1.
    ///
    /// #### Returns
    ///
    /// the count
    public int getFittingColumns() {
        int columns = getVisibleColumns().length;
        int[] b = new int[4];
        int n = 0;
        int left = -1;
        for (int c = 0; c < columns; c++) {
            getCellBounds(0, c, b);
            if (left < 0) {
                left = b[0];
            }
            if (b[0] - left + b[2] > getBodyWidth()) {
                break;
            }
            n++;
        }
        return Math.max(1, n);
    }

    /// The topmost chart under a point in this component's coordinates, or -1.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x
    ///
    /// - `y`: the y
    ///
    /// #### Returns
    ///
    /// the chart's index, or -1
    public int chartAt(int x, int y) {
        if (y < getHeaderHeight()) {
            return -1;
        }
        List<SheetChart> all = sheet.getCharts();
        int[] b = new int[4];
        for (int i = all.size() - 1; i >= 0; i--) {
            if (getChartBounds(all.get(i), b) && x >= b[0] && x < b[0] + b[2] && y >= b[1] && y < b[1] + b[3]) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void tapped(int x, int y, boolean doubleTap) {
        int hit = chartAt(x, y);
        if (hit >= 0) {
            selectChart(hit);
            return;
        }
        if (selected >= 0) {
            selectChart(-1);
        }
        super.tapped(x, y, doubleTap);
    }

    /// Shows a sheet's frozen panes in a grid. The sheet counts its rows from the first, and
    /// a header row the grid draws as its header is one of them, so the grid pins one fewer.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid showing the sheet
    /// - `s`: the sheet
    static void showFrozen(DataGrid grid, Sheet s) {
        grid.setFrozenColumns(s.getFrozenColumns());
        grid.setFrozenRows(Math.max(0, s.getFrozenRows() - (s.isHeaderRow() ? 1 : 0)));
    }
}
