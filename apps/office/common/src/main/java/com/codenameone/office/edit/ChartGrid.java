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
import com.codename1.spreadsheet.Workbook;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.SheetChartListener;
import com.codename1.spreadsheet.SheetLayoutListener;
import com.codename1.spreadsheet.SheetPicture;
import com.codename1.spreadsheet.WorkbookListener;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.chart.Chart;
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
    private final List<Chart> pictures = new ArrayList<Chart>();
    private List<SheetChart> drawn = new ArrayList<SheetChart>();
    private boolean stale = true;
    private int selected = -1;
    private final int[] cell = new int[4];
    private final int[] corner = new int[4];
    // the picture selected, -1 for none; a picture and a chart are never selected together
    private int selectedPicture = -1;
    // the images of the pictures, decoded once per picture; a live part's, per part content
    private final HashMap<SheetPicture, Image> images = new HashMap<SheetPicture, Image>();
    private final HashMap<String, Object[]> partImages = new HashMap<String, Object[]>();
    // a picture being dragged: 0 none, 1 moving, 2 resizing by its corner; where it started,
    // and how far the pointer has gone
    private int dragging;
    private int dragX;
    private int dragY;
    private int dragDX;
    private int dragDY;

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
        selectedPicture = -1;
        images.clear();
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
            if (selectedPicture >= sheet.getPictures().size()) {
                selectedPicture = -1;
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
        if (index >= 0) {
            selectedPicture = -1;
        }
        repaint();
    }

    /// The picture selected, which a drag moves or resizes and Delete removes.
    ///
    /// #### Returns
    ///
    /// its index in the sheet's pictures, or -1 for none
    public int getSelectedPicture() {
        return selectedPicture;
    }

    /// Selects a picture, or none.
    ///
    /// #### Parameters
    ///
    /// - `index`: its index in the sheet's pictures, or -1 for none
    public void selectPicture(int index) {
        selectedPicture = index;
        if (index >= 0) {
            selected = -1;
        }
        repaint();
    }

    /// Removes the selected picture, as a step to undo.
    ///
    /// #### Returns
    ///
    /// whether one was selected
    public boolean deleteSelectedPicture() {
        List<SheetPicture> all = sheet.getPictures();
        if (selectedPicture < 0 || selectedPicture >= all.size()) {
            return false;
        }
        all.remove(selectedPicture);
        selectedPicture = -1;
        sheet.setPictures(all);
        return true;
    }

    /// Where a picture is drawn now, in this component's coordinates, as for a chart.
    ///
    /// #### Parameters
    ///
    /// - `p`: the picture
    /// - `out`: four ints, x, y, width, height
    ///
    /// #### Returns
    ///
    /// whether it is placed
    public boolean getPictureBounds(SheetPicture p, int[] out) {
        return place(p.getRow(), p.getColumn(), p.getRows(), p.getColumns(), out);
    }

    /// The picture at a point, the top one first.
    ///
    /// #### Parameters
    ///
    /// - `x`: in this component's coordinates
    /// - `y`: in this component's coordinates
    ///
    /// #### Returns
    ///
    /// its index, or -1
    public int pictureAt(int x, int y) {
        if (y < getHeaderHeight()) {
            return -1;
        }
        List<SheetPicture> all = sheet.getPictures();
        int[] b = new int[4];
        for (int i = all.size() - 1; i >= 0; i--) {
            if (getPictureBounds(all.get(i), b) && x >= b[0] && x < b[0] + b[2] && y >= b[1] && y < b[1] + b[3]) {
                return i;
            }
        }
        return -1;
    }

    // the size of the square in a selected picture's corner that resizes it
    private static int handle() {
        return Math.max(8, Display.getInstance().convertToPixels(2.5f));
    }

    @Override
    protected boolean editStarted(int x, int y, EditTrigger trigger) {
        List<SheetPicture> all = sheet.getPictures();
        int hit = pictureAt(x, y);
        if (hit < 0 || hit != selectedPicture && trigger != EditTrigger.LONG_PRESS
                && trigger != EditTrigger.DRAG) {
            return super.editStarted(x, y, trigger);
        }
        if (hit != selectedPicture) {
            selectPicture(hit);
        }
        int[] b = new int[4];
        getPictureBounds(all.get(hit), b);
        int h = handle();
        dragging = x >= b[0] + b[2] - h && y >= b[1] + b[3] - h ? 2 : 1;
        dragX = x;
        dragY = y;
        dragDX = 0;
        dragDY = 0;
        return true;
    }

    @Override
    protected void editMoved(int x, int y) {
        if (dragging == 0) {
            super.editMoved(x, y);
            return;
        }
        dragDX = x - dragX;
        dragDY = y - dragY;
        repaint();
    }

    @Override
    protected void editEnded(boolean committed) {
        if (dragging == 0) {
            super.editEnded(committed);
            return;
        }
        int mode = dragging;
        dragging = 0;
        List<SheetPicture> all = sheet.getPictures();
        if (!committed || selectedPicture < 0 || selectedPicture >= all.size()) {
            repaint();
            return;
        }
        SheetPicture p = all.get(selectedPicture);
        int top = SheetData.viewRow(this, p.getRow());
        if (top < 0) {
            return;
        }
        // whole cells, as the anchor is a cell: the drag in pixels over the anchor cell's size
        getCellBounds(top, Math.min(p.getColumn(), getVisibleColumns().length - 1), cell);
        int columns = Math.round(dragDX / (float) Math.max(1, cell[2]));
        int rows = Math.round(dragDY / (float) Math.max(1, cell[3]));
        moveSelectedPicture(mode == 2, rows, columns);
    }

    /// Moves the selected picture by whole cells, or grows it by them from its bottom right
    /// corner, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `resize`: grow or shrink it instead of moving it
    /// - `rows`: the rows down, negative up
    /// - `columns`: the columns right, negative left
    public void moveSelectedPicture(boolean resize, int rows, int columns) {
        List<SheetPicture> all = sheet.getPictures();
        if (selectedPicture < 0 || selectedPicture >= all.size() || rows == 0 && columns == 0) {
            repaint();
            return;
        }
        SheetPicture p = all.get(selectedPicture);
        SheetPicture next = resize
                ? p.withPlace(p.getRow(), p.getColumn(), Math.max(1, p.getRows() + rows),
                        Math.max(1, p.getColumns() + columns))
                : p.withPlace(Math.max(0, p.getRow() + rows), Math.max(0, p.getColumn() + columns), p.getRows(),
                        p.getColumns());
        all.set(selectedPicture, next);
        sheet.setPictures(all);
    }

    // the cells the last copy or cut took, outlined in moving dashes until Escape or a paste
    // of the cut; sheet rows and columns
    private int[] copyRange;
    private com.codename1.ui.util.UITimer ants;
    private int antsPhase;

    /// Outlines the cells a copy or cut took with marching dashes, or stops with null.
    ///
    /// #### Parameters
    ///
    /// - `range`: first row, first column, last row, last column on the sheet, or null
    public void setCopyRange(int[] range) {
        copyRange = range == null ? null : new int[]{range[0], range[1], range[2], range[3]};
        if (ants != null) {
            ants.cancel();
            ants = null;
        }
        if (copyRange != null && getComponentForm() != null) {
            ants = com.codename1.ui.util.UITimer.timer(120, true, getComponentForm(), () -> {
                antsPhase = (antsPhase + 1) % 8;
                repaint();
            });
        }
        repaint();
    }

    /// The cells the copy outline marks, or null.
    ///
    /// #### Returns
    ///
    /// first row, first column, last row, last column, or null
    public int[] getCopyRange() {
        return copyRange;
    }

    private void paintCopyRange(Graphics g, int x, int y, int[] b) {
        if (copyRange == null) {
            return;
        }
        int r0 = SheetData.viewRow(this, copyRange[0]);
        int c0 = SheetData.visibleColumn(this, copyRange[1]);
        int r1 = SheetData.viewRow(this, copyRange[2]);
        int c1 = SheetData.visibleColumn(this, copyRange[3]);
        if (r0 < 0 || c0 < 0 || r1 < 0 || c1 < 0) {
            return;
        }
        getCellBounds(r0, c0, b);
        int left = b[0];
        int top = b[1];
        getCellBounds(r1, c1, b);
        int right = b[0] + b[2];
        int bottom = b[1] + b[3];
        if (right <= left || bottom <= top) {
            return;
        }
        int color = g.getColor();
        int alpha = g.getAlpha();
        g.setAlpha(255);
        g.setColor(accent());
        int w = Math.max(1, com.codename1.ui.CN.convertToPixels(0.4f));
        dashes(g, x + left, y + top, right - left, true, w);
        dashes(g, x + left, y + bottom - w, right - left, true, w);
        dashes(g, x + left, y + top, bottom - top, false, w);
        dashes(g, x + right - w, y + top, bottom - top, false, w);
        g.setColor(color);
        g.setAlpha(alpha);
    }

    // a dashed edge, the dashes shifted by the phase so the outline moves
    private void dashes(Graphics g, int x, int y, int length, boolean across, int w) {
        int dash = Math.max(4, w * 4);
        for (int at = antsPhase * dash / 4 - dash; at < length; at += dash * 2) {
            int from = Math.max(0, at);
            int to = Math.min(length, at + dash);
            if (to <= from) {
                continue;
            }
            if (across) {
                g.fillRect(x + from, y, to - from, w);
            } else {
                g.fillRect(x, y + from, w, to - from);
            }
        }
    }

    @Override
    public void keyPressed(int keyCode) {
        // Alt+Down opens the selected cell's list of choices, as in Excel
        if (listPicker != null && Display.getInstance().isAltKeyDown()
                && Display.getInstance().getGameAction(keyCode) == Display.GAME_DOWN
                && getListButtonBounds(new int[4])) {
            listPicker.run();
            return;
        }
        // Escape takes the copy outline away, and with it a pending cut, as in a spreadsheet
        if (keyCode == 27 && copyRange != null && !isEditing()) {
            setCopyRange(null);
            SheetClipboard.forgetCopy();
            return;
        }
        // Delete and Backspace remove a selected picture, as they remove a selected object anywhere
        if (selectedPicture >= 0 && (keyCode == 8 || keyCode == 127 || keyCode == -8)
                && deleteSelectedPicture()) {
            return;
        }
        super.keyPressed(keyCode);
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
        return place(chart.getRow(), chart.getColumn(), chart.getRows(), chart.getColumns(), out);
    }

    // the rectangle of a block of cells from its top left one, as charts and pictures are drawn
    private boolean place(int row, int column, int rows, int columnCount, int[] out) {
        int top = SheetData.viewRow(this, row);
        int columns = getVisibleColumns().length;
        if (top < 0 || column >= columns) {
            return false;
        }
        getCellBounds(top, column, cell);
        int lastColumn = Math.min(columns - 1, column + columnCount - 1);
        getCellBounds(top, lastColumn, corner);
        out[0] = cell[0];
        out[1] = cell[1];
        out[2] = Math.max(cell[2], corner[0] + corner[2] - cell[0]);
        out[3] = Math.max(cell[3], cell[3] * rows);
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
            Chart p = pictures.get(i);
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
        paintPictures(g, x, y, b);
        paintSparklines(g, x, y, b);
        paintNotes(g, x, y, b);
        paintFindMatches(g, x, y, b);
        paintCopyRange(g, x, y, b);
        paintLeadCell(g, x, y, b);
        paintListButton(g, x, y, b);
        g.setClip(cx, cy, cw, ch);
    }

    // The cell the keyboard is on, ringed in the accent as a spreadsheet does: the grid
    // selects whole rows, and the tint alone did not say which cell of the row a typed
    // value lands in. Not while a chart is selected, which is then what an edit acts on.
    // A comment is a small triangle in the cell's top right corner, a link a line under it,
    // as spreadsheets show them
    // The pictures over the charts, each scaled to its cells; a live part is drawn from the
    // part's content as it is now, its snapshot only when the part cannot be found. The
    // selected one has the accent border and the corner that resizes it, and follows a drag.
    private void paintPictures(Graphics g, int x, int y, int[] b) {
        List<SheetPicture> all = sheet.getPictures();
        if (all.isEmpty()) {
            if (!images.isEmpty()) {
                images.clear();
            }
            return;
        }
        if (images.size() > all.size() * 2) {
            images.keySet().retainAll(all);
        }
        int color = g.getColor();
        int alpha = g.getAlpha();
        for (int i = 0; i < all.size(); i++) {
            SheetPicture p = all.get(i);
            if (!getPictureBounds(p, b)) {
                continue;
            }
            int px = x + b[0];
            int py = y + b[1];
            int pw = b[2];
            int ph = b[3];
            if (i == selectedPicture && dragging == 1) {
                px += dragDX;
                py += dragDY;
            } else if (i == selectedPicture && dragging == 2) {
                pw = Math.max(8, pw + dragDX);
                ph = Math.max(8, ph + dragDY);
            }
            Image img = imageOf(p, pw, ph);
            g.setAlpha(255);
            if (img != null) {
                g.drawImage(img, px, py, pw, ph);
            } else {
                g.setColor(0xffffff);
                g.fillRect(px, py, pw, ph);
            }
            if (i == selectedPicture) {
                g.setColor(accent());
                g.drawRect(px, py, pw - 1, ph - 1);
                g.drawRect(px + 1, py + 1, pw - 3, ph - 3);
                int h = handle();
                g.fillRect(px + pw - h, py + ph - h, h, h);
            } else {
                g.setColor(0x8a919e);
                g.setAlpha(64);
                g.drawRect(px, py, pw - 1, ph - 1);
            }
        }
        g.setColor(color);
        g.setAlpha(alpha);
    }

    private Image imageOf(SheetPicture p, int w, int h) {
        String partId = Embeds.partOf(p.getName());
        com.codenameone.office.model.OfficeFile.Part part = Embeds.part(partId);
        if (part != null) {
            Object[] cached = partImages.get(partId);
            byte[] data = part.getData();
            if (cached != null && cached[0] == data && ((Image) cached[1]).getWidth() == w //NOPMD CompareObjectsWithEquals - the part's content is replaced, never changed in place
                    && ((Image) cached[1]).getHeight() == h) {
                return (Image) cached[1];
            }
            Image live = Embeds.render(part, w, h);
            if (live != null) {
                partImages.put(partId, new Object[] {data, live});
                return live;
            }
        }
        Image img = images.get(p);
        if (img == null && !images.containsKey(p)) {
            try {
                byte[] d = p.getData();
                img = Image.createImage(d, 0, d.length);
            } catch (RuntimeException e) {
                img = null;
            }
            images.put(p, img);
        }
        return img;
    }

    // each sparkline inside its cell, over what the cell holds, as a spreadsheet draws it
    private void paintSparklines(Graphics g, int x, int y, int[] b) {
        List<com.codename1.spreadsheet.SheetSparkline> all = sheet.getSparklines();
        int columns = getVisibleColumns().length;
        for (com.codename1.spreadsheet.SheetSparkline p : all) {
            int view = SheetData.viewRow(this, p.getRow());
            if (view < 0 || p.getColumn() >= columns) {
                continue;
            }
            getCellBounds(view, p.getColumn(), b);
            if (b[2] <= 0 || b[3] <= 0) {
                continue;
            }
            SheetSparklines.draw(g, p.getType(), p.getColor(), p.isMarkers(), p.values(sheet), x + b[0], y + b[1],
                    b[2], b[3]);
        }
    }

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

    private int[] findMatches = new int[0];

    /// Highlights the cells a find matched, until it is given an empty array.
    ///
    /// #### Parameters
    ///
    /// - `cells`: (sheet row, sheet column) pairs
    public void setFindMatches(int[] cells) {
        findMatches = cells == null ? new int[0] : cells;
        repaint();
    }

    /// The cells a find highlights now.
    ///
    /// #### Returns
    ///
    /// (sheet row, sheet column) pairs, empty when nothing is highlighted
    public int[] getFindMatches() {
        return findMatches;
    }

    // every match a translucent wash of the accent, as find in a spreadsheet marks them
    private void paintFindMatches(Graphics g, int x, int y, int[] b) {
        if (findMatches.length == 0) {
            return;
        }
        int color = g.getColor();
        int alpha = g.getAlpha();
        g.setColor(accent());
        g.setAlpha(64);
        for (int i = 0; i + 1 < findMatches.length; i += 2) {
            int vr = SheetData.viewRow(this, findMatches[i]);
            int vc = SheetData.visibleColumn(this, findMatches[i + 1]);
            if (vr < 0 || vc < 0) {
                continue;
            }
            getCellBounds(vr, vc, b);
            if (b[2] > 0 && b[3] > 0) {
                g.fillRect(x + b[0], y + b[1], b[2], b[3]);
            }
        }
        g.setColor(color);
        g.setAlpha(alpha);
    }

    private void paintLeadCell(Graphics g, int x, int y, int[] b) {
        int row = getSelectedRow();
        int column = getSelectedColumn();
        if (selected >= 0 || selectedPicture >= 0 || row < 0 || column < 0) {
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

    /// How many rows from the first fit down the grid's body as it is laid out now, at
    /// least 1.
    ///
    /// #### Returns
    ///
    /// the count
    public int getFittingRows() {
        int[] b = new int[4];
        int h = 0;
        int n = 0;
        int rows = getRowCount();
        for (int r = 0; r < rows; r++) {
            getCellBounds(r, 0, b);
            h += b[3];
            if (h > getBodyHeight()) {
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

    // opens the selected cell's list of choices (a data validation list), set by the sheet's
    // commands; null where there is none to open
    private Runnable listPicker;

    /// Sets what opens the selected cell's list of choices: the cell then shows a drop-down
    /// button, a click on it or Alt+Down opens the list.
    ///
    /// #### Parameters
    ///
    /// - `picker`: opens the list, or null
    public void setListPicker(Runnable picker) {
        listPicker = picker;
        repaint();
    }

    /// Where the selected cell's drop-down button is, in this component's coordinates: x, y,
    /// width, height into `out`. False when the selected cell has no list of choices.
    ///
    /// #### Parameters
    ///
    /// - `out`: four ints
    ///
    /// #### Returns
    ///
    /// whether the button shows
    public boolean getListButtonBounds(int[] out) {
        if (listPicker == null || isEditing() || selected >= 0 || selectedPicture >= 0) {
            return false;
        }
        int row = getSelectedRow();
        int column = getSelectedColumn();
        Sheet sh = SheetData.sheetOf(this);
        int[] r = SheetData.selection(this);
        if (row < 0 || column < 0 || sh == null || r.length < 4
                || sh.getValidationChoices(r[0], r[1]).isEmpty()) {
            return false;
        }
        getCellBounds(row, column, out);
        if (out[2] <= 0 || out[3] <= 0) {
            return false;
        }
        // a square button beside the cell, as Numbers and Excel draw it: outside the cell, so
        // it never covers a right-aligned value. Only where the grid has no room beside the
        // cell does it sit inside the cell's trailing edge.
        int size = Math.max(Math.min(out[3], com.codename1.ui.CN.convertToPixels(4.5f)),
                com.codename1.ui.CN.convertToPixels(3f));
        int top = out[1] + (out[3] - size) / 2;
        int bx;
        if (isRTL()) {
            bx = out[0] - size >= 0 ? out[0] - size : out[0];
        } else {
            int right = out[0] + out[2];
            bx = right + size <= getWidth() ? right : right - size;
        }
        out[0] = bx;
        out[1] = top;
        out[2] = size;
        out[3] = size;
        return true;
    }

    // the drop-down button of the selected cell when it has a list of choices: a raised box
    // with a chevron, in the grid's own neutral tones
    private void paintListButton(Graphics g, int x, int y, int[] b) {
        if (!getListButtonBounds(b)) {
            return;
        }
        int color = g.getColor();
        int alpha = g.getAlpha();
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        g.setAlpha(255);
        boolean dark = com.codenameone.office.ui.Appearance.isDark();
        int bx = x + b[0];
        int by = y + b[1];
        int s = b[2];
        int radius = Math.max(2, s / 5);
        g.setColor(dark ? 0x3a3e48 : 0xf4f5f7);
        g.fillRoundRect(bx, by, s - 1, s - 1, radius, radius);
        g.setColor(dark ? 0x5a606e : 0xb9bec8);
        g.drawRoundRect(bx, by, s - 1, s - 1, radius, radius);
        // a chevron of two strokes, centred
        g.setColor(dark ? 0xe8eaef : 0x3c414b);
        int cx = bx + s / 2;
        int cy = by + s / 2;
        int half = Math.max(2, s / 5);
        int stroke = Math.max(1, s / 14);
        for (int i = 0; i < stroke + 1; i++) {
            g.drawLine(cx - half, cy - half / 2 + i, cx, cy + half / 2 + i);
            g.drawLine(cx, cy + half / 2 + i, cx + half, cy - half / 2 + i);
        }
        g.setAntiAliased(aa);
        g.setColor(color);
        g.setAlpha(alpha);
    }

    @Override
    protected void tapped(int x, int y, boolean doubleTap) {
        int[] lb = new int[4];
        if (getListButtonBounds(lb) && x >= lb[0] && x < lb[0] + lb[2] && y >= lb[1] && y < lb[1] + lb[3]) {
            listPicker.run();
            return;
        }
        int picture = pictureAt(x, y);
        if (picture >= 0) {
            selectPicture(picture);
            requestFocus();
            return;
        }
        if (selectedPicture >= 0) {
            selectPicture(-1);
        }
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
