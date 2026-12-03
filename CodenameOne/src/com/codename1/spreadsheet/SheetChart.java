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

/// A chart on a sheet: the cells it plots, how it plots them and where it sits. Immutable;
/// the `with` methods answer a changed copy, and `Sheet.setCharts` puts charts on a sheet.
///
/// The data is a block of cells read the way Excel reads one: when the top row holds text
/// it names the series, and when the left column holds text it labels the categories. Each
/// further column is one series (for a pie, the first one is plotted).
///
/// The chart sits over the grid with its top left corner on the cell at `getRow`,
/// `getColumn`, and spans `getRows` rows and `getColumns` columns. Inserting or removing rows
/// and columns moves both the anchor and the data, as it moves a formula's references.
public final class SheetChart {
    /// Vertical bars, one group per category.
    public static final int COLUMN = 0;
    /// Horizontal bars.
    public static final int BAR = 1;
    /// A line per series.
    public static final int LINE = 2;
    /// Slices of the first series.
    public static final int PIE = 3;
    /// Points: the first column gives x, each further column a series of y.
    public static final int SCATTER = 4;

    private final int type;
    private final String title;
    private final int firstRow;
    private final int firstColumn;
    private final int lastRow;
    private final int lastColumn;
    private final int row;
    private final int column;
    private final int rows;
    private final int columns;

    /// A chart of a block of cells, placed to the right of it.
    ///
    /// #### Parameters
    ///
    /// - `type`: `COLUMN`, `BAR`, `LINE`, `PIE` or `SCATTER`
    ///
    /// - `firstRow`: the top row of the data
    ///
    /// - `firstColumn`: its left column
    ///
    /// - `lastRow`: its bottom row
    ///
    /// - `lastColumn`: its right column
    public SheetChart(int type, int firstRow, int firstColumn, int lastRow, int lastColumn) {
        this(type, null, firstRow, firstColumn, lastRow, lastColumn, firstRow, lastColumn + 2, 15, 6);
    }

    /// The XLSX source's anchor when it was not a two-cell one: `oneCellAnchor` or
    /// `absoluteAnchor`, with `xlsxAnchorHead` (its `xdr:pos` and `xdr:ext` as written) and
    /// the place `xlsxAnchorPlace` it was read at. Never copied by the `with` methods, so a
    /// changed chart is written from the model.
    String xlsxAnchorKind;
    String xlsxAnchorHead;
    int[] xlsxAnchorPlace;

    /// Whether the source's own anchor still describes where this chart is.
    boolean keepsSourceAnchor() {
        int[] a = xlsxAnchorPlace;
        return xlsxAnchorKind != null && xlsxAnchorHead != null && a != null && a[0] == row && a[1] == column
                && a[2] == rows && a[3] == columns;
    }

    private SheetChart(int type, String title, int firstRow, int firstColumn, int lastRow, int lastColumn,
            int row, int column, int rows, int columns) {
        if (type < COLUMN || type > SCATTER) {
            throw new IllegalArgumentException("Not a chart type: " + type);
        }
        if (firstRow < 0 || firstColumn < 0 || lastRow < firstRow || lastColumn < firstColumn
                || lastRow > Node.MAX_ROW || lastColumn > Node.MAX_COL) {
            throw new IllegalArgumentException("Not a block of cells: " + firstRow + "," + firstColumn + " to "
                    + lastRow + "," + lastColumn);
        }
        if (row < 0 || column < 0 || rows < 1 || columns < 1) {
            throw new IllegalArgumentException("Not a place on the sheet: " + row + "," + column + " " + rows + "x"
                    + columns);
        }
        this.type = type;
        this.title = title == null || title.length() == 0 ? null : title;
        this.firstRow = firstRow;
        this.firstColumn = firstColumn;
        this.lastRow = lastRow;
        this.lastColumn = lastColumn;
        this.row = Math.min(row, Node.MAX_ROW);
        this.column = Math.min(column, Node.MAX_COL);
        this.rows = rows;
        this.columns = columns;
    }

    /// The kind of chart.
    ///
    /// #### Returns
    ///
    /// `COLUMN`, `BAR`, `LINE`, `PIE` or `SCATTER`
    public int getType() {
        return type;
    }

    /// The title shown over the chart.
    ///
    /// #### Returns
    ///
    /// the title, or null for none
    public String getTitle() {
        return title;
    }

    /// The top row of the data.
    ///
    /// #### Returns
    ///
    /// the row
    public int getFirstRow() {
        return firstRow;
    }

    /// The left column of the data.
    ///
    /// #### Returns
    ///
    /// the column
    public int getFirstColumn() {
        return firstColumn;
    }

    /// The bottom row of the data.
    ///
    /// #### Returns
    ///
    /// the row
    public int getLastRow() {
        return lastRow;
    }

    /// The right column of the data.
    ///
    /// #### Returns
    ///
    /// the column
    public int getLastColumn() {
        return lastColumn;
    }

    /// The row of the chart's top left corner.
    ///
    /// #### Returns
    ///
    /// the row
    public int getRow() {
        return row;
    }

    /// The column of the chart's top left corner.
    ///
    /// #### Returns
    ///
    /// the column
    public int getColumn() {
        return column;
    }

    /// How many rows the chart spans.
    ///
    /// #### Returns
    ///
    /// the count, 1 or more
    public int getRows() {
        return rows;
    }

    /// How many columns the chart spans.
    ///
    /// #### Returns
    ///
    /// the count, 1 or more
    public int getColumns() {
        return columns;
    }

    /// This chart drawn as another kind.
    ///
    /// #### Parameters
    ///
    /// - `type`: the kind
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withType(int type) {
        return new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column, rows, columns);
    }

    /// This chart with another title.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title, or null for none
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withTitle(String title) {
        return new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column, rows, columns);
    }

    /// This chart plotting another block of cells.
    ///
    /// #### Parameters
    ///
    /// - `firstRow`: the top row
    ///
    /// - `firstColumn`: the left column
    ///
    /// - `lastRow`: the bottom row
    ///
    /// - `lastColumn`: the right column
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withData(int firstRow, int firstColumn, int lastRow, int lastColumn) {
        return new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column, rows, columns);
    }

    /// This chart placed elsewhere, or sized differently.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the top left corner
    ///
    /// - `column`: its column
    ///
    /// - `rows`: how many rows it spans
    ///
    /// - `columns`: how many columns it spans
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withPlace(int row, int column, int rows, int columns) {
        return new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column, rows, columns);
    }

    /// This chart after rows or columns were inserted (a positive `delta`) or removed (a
    /// negative one) at `at`; null when the whole of its data was removed.
    SheetChart shifted(boolean byRows, int at, int delta) {
        int[] data = byRows ? new int[] {firstRow, lastRow} : new int[] {firstColumn, lastColumn};
        int[] moved = shiftSpan(data[0], data[1], at, delta);
        if (moved == null) {
            return null;
        }
        int anchor = byRows ? row : column;
        int place = anchor < at ? anchor : (delta < 0 && anchor < at - delta ? at : anchor + delta);
        if (byRows) {
            return new SheetChart(type, title, moved[0], firstColumn, moved[1], lastColumn, place, column, rows,
                    columns);
        }
        return new SheetChart(type, title, firstRow, moved[0], lastRow, moved[1], row, place, rows, columns);
    }

    private static int[] shiftSpan(int first, int last, int at, int delta) {
        if (delta > 0) {
            return new int[] {first >= at ? first + delta : first, last >= at ? last + delta : last};
        }
        int end = at - delta;
        // the removed lines inside the span drop out of it; lines past them move up
        int f = first < at ? first : (first < end ? at : first + delta);
        int l = last < at ? last : (last < end ? at - 1 : last + delta);
        return l < f ? null : new int[] {f, l};
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SheetChart)) {
            return false;
        }
        SheetChart c = (SheetChart) o;
        return type == c.type && firstRow == c.firstRow && firstColumn == c.firstColumn && lastRow == c.lastRow
                && lastColumn == c.lastColumn && row == c.row && column == c.column && rows == c.rows
                && columns == c.columns && (title == null ? c.title == null : title.equals(c.title));
    }

    @Override
    public int hashCode() {
        int h = type;
        h = h * 31 + firstRow;
        h = h * 31 + firstColumn;
        h = h * 31 + lastRow;
        h = h * 31 + lastColumn;
        h = h * 31 + row;
        h = h * 31 + column;
        h = h * 31 + rows;
        h = h * 31 + columns;
        return h * 31 + (title == null ? 0 : title.hashCode());
    }

    @Override
    public String toString() {
        return "SheetChart[type=" + type + ", data=" + firstRow + "," + firstColumn + ":" + lastRow + "," + lastColumn
                + ", at=" + row + "," + column + ", size=" + rows + "x" + columns + ", title=" + title + "]";
    }
}
