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

/// A sparkline: a small chart of one row or column of values, drawn inside one cell, as
/// Excel's Insert > Sparklines makes it. Immutable; the `with` methods answer a changed
/// copy. A sheet keeps its sparklines with `Sheet#setSparklines(java.util.List)`, and an
/// Excel workbook carries them as its `x14:sparklineGroups`.
///
/// The values are a block of cells, by default on the sheet the sparkline is on; one that
/// names another sheet keeps its addresses when this sheet's rows or columns move.
public final class SheetSparkline {
    /// A line through the values.
    public static final int LINE = 0;

    /// A column per value.
    public static final int COLUMN = 1;

    /// A bar up for each positive value and down for each negative one, all the same height.
    public static final int WIN_LOSS = 2;

    private final int type;
    private final int row;
    private final int column;
    private final String dataSheet;
    private final int firstRow;
    private final int firstColumn;
    private final int lastRow;
    private final int lastColumn;
    private final int color;
    private final boolean markers;

    /// A sparkline in the cell at `row`, `column` of the values in a block of the same sheet,
    /// in Excel's default colour and without markers.
    ///
    /// #### Parameters
    ///
    /// - `type`: `#LINE`, `#COLUMN` or `#WIN_LOSS`
    /// - `row`: the row of the cell it is drawn in
    /// - `column`: the column of that cell
    /// - `firstRow`: the first row of the values
    /// - `firstColumn`: the first column of the values
    /// - `lastRow`: the last row of the values
    /// - `lastColumn`: the last column of the values
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for an unknown type or a block or cell outside a sheet
    public SheetSparkline(int type, int row, int column, int firstRow, int firstColumn, int lastRow,
            int lastColumn) {
        this(type, row, column, null, firstRow, firstColumn, lastRow, lastColumn, 0x376092, false);
    }

    private SheetSparkline(int type, int row, int column, String dataSheet, int firstRow, int firstColumn,
            int lastRow, int lastColumn, int color, boolean markers) {
        if (type < LINE || type > WIN_LOSS) {
            throw new IllegalArgumentException("Unknown sparkline type " + type);
        }
        if (row < 0 || column < 0 || firstRow < 0 || firstColumn < 0 || lastRow < firstRow
                || lastColumn < firstColumn) {
            throw new IllegalArgumentException("A sparkline outside the sheet");
        }
        this.type = type;
        this.row = row;
        this.column = column;
        this.dataSheet = dataSheet;
        this.firstRow = firstRow;
        this.firstColumn = firstColumn;
        this.lastRow = lastRow;
        this.lastColumn = lastColumn;
        this.color = color & 0xffffff;
        this.markers = markers;
    }

    /// `#LINE`, `#COLUMN` or `#WIN_LOSS`.
    public int getType() {
        return type;
    }

    /// The row of the cell the sparkline is drawn in.
    public int getRow() {
        return row;
    }

    /// The column of the cell the sparkline is drawn in.
    public int getColumn() {
        return column;
    }

    /// The name of the sheet holding the values; null for the sheet the sparkline is on.
    public String getDataSheet() {
        return dataSheet;
    }

    /// The first row of the values.
    public int getFirstRow() {
        return firstRow;
    }

    /// The first column of the values.
    public int getFirstColumn() {
        return firstColumn;
    }

    /// The last row of the values.
    public int getLastRow() {
        return lastRow;
    }

    /// The last column of the values.
    public int getLastColumn() {
        return lastColumn;
    }

    /// The colour of the line or columns, as 0xRRGGBB.
    public int getColor() {
        return color;
    }

    /// Whether a line sparkline marks each value with a dot.
    public boolean isMarkers() {
        return markers;
    }

    /// This sparkline drawn as `type`.
    ///
    /// #### Parameters
    ///
    /// - `type`: `#LINE`, `#COLUMN` or `#WIN_LOSS`
    public SheetSparkline withType(int type) {
        return new SheetSparkline(type, row, column, dataSheet, firstRow, firstColumn, lastRow, lastColumn, color,
                markers);
    }

    /// This sparkline in `color`.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    public SheetSparkline withColor(int color) {
        return new SheetSparkline(type, row, column, dataSheet, firstRow, firstColumn, lastRow, lastColumn, color,
                markers);
    }

    /// This sparkline with or without a dot on each value of a line.
    ///
    /// #### Parameters
    ///
    /// - `markers`: true for the dots
    public SheetSparkline withMarkers(boolean markers) {
        return new SheetSparkline(type, row, column, dataSheet, firstRow, firstColumn, lastRow, lastColumn, color,
                markers);
    }

    /// This sparkline of the values on another sheet.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the name of that sheet; null for the sheet the sparkline is on
    public SheetSparkline withDataSheet(String sheet) {
        return new SheetSparkline(type, row, column, sheet, firstRow, firstColumn, lastRow, lastColumn, color,
                markers);
    }

    /// The values of this sparkline, in order, read from `sheet`; a cell holding no number
    /// is NaN, a gap.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet the sparkline is on
    public double[] values(Sheet sheet) {
        Sheet source = sheet;
        if (dataSheet != null) {
            source = sheet.getWorkbook().getSheet(dataSheet);
            if (source == null) {
                return new double[0];
            }
        }
        int n = (lastRow - firstRow + 1) * (lastColumn - firstColumn + 1);
        double[] out = new double[Math.min(n, 10000)];
        int i = 0;
        for (int r = firstRow; r <= lastRow && i < out.length; r++) {
            for (int c = firstColumn; c <= lastColumn && i < out.length; c++) {
                Object v = source.getCellValue(r, c);
                out[i++] = v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
            }
        }
        return out;
    }

    // after rows or columns at `at` moved by `delta` on this sheet: null when the cell it is
    // in, or all of its values, went away
    SheetSparkline shifted(String sheetName, boolean byRows, int at, int delta) {
        int place = byRows ? row : column;
        int moved;
        if (place < at) {
            moved = place;
        } else if (delta < 0 && place < at - delta) {
            return null;
        } else {
            moved = place + delta;
        }
        int f = byRows ? firstRow : firstColumn;
        int l = byRows ? lastRow : lastColumn;
        if (dataSheet == null || dataSheet.equalsIgnoreCase(sheetName)) {
            int[] span = shiftSpan(f, l, at, delta);
            if (span == null) {
                return null;
            }
            f = span[0];
            l = span[1];
        }
        if (byRows) {
            return new SheetSparkline(type, moved, column, dataSheet, f, firstColumn, l, lastColumn, color, markers);
        }
        return new SheetSparkline(type, row, moved, dataSheet, firstRow, f, lastRow, l, color, markers);
    }

    // the same, for a move on the sheet of another name that the values may be on
    SheetSparkline dataShifted(String sheetName, boolean byRows, int at, int delta) {
        if (dataSheet == null || !dataSheet.equalsIgnoreCase(sheetName)) {
            return this;
        }
        int[] span = shiftSpan(byRows ? firstRow : firstColumn, byRows ? lastRow : lastColumn, at, delta);
        if (span == null) {
            return null;
        }
        return byRows ? new SheetSparkline(type, row, column, dataSheet, span[0], firstColumn, span[1], lastColumn,
                color, markers)
                : new SheetSparkline(type, row, column, dataSheet, firstRow, span[0], lastRow, span[1], color, markers);
    }

    SheetSparkline renamed(String old, String next) {
        return dataSheet == null || !dataSheet.equalsIgnoreCase(old) ? this
                : new SheetSparkline(type, row, column, next, firstRow, firstColumn, lastRow, lastColumn, color, markers);
    }

    private static int[] shiftSpan(int first, int last, int at, int delta) {
        if (delta > 0) {
            return new int[] {first >= at ? first + delta : first, last >= at ? last + delta : last};
        }
        int end = at - delta;
        int f = first < at ? first : (first < end ? at : first + delta);
        int l = last < at ? last : (last < end ? at - 1 : last + delta);
        return l < f ? null : new int[] {f, l};
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SheetSparkline)) {
            return false;
        }
        SheetSparkline s = (SheetSparkline) o;
        return type == s.type && row == s.row && column == s.column && firstRow == s.firstRow
                && firstColumn == s.firstColumn && lastRow == s.lastRow && lastColumn == s.lastColumn
                && color == s.color && markers == s.markers
                && (dataSheet == null ? s.dataSheet == null : dataSheet.equals(s.dataSheet));
    }

    @Override
    public int hashCode() {
        int h = type;
        h = h * 31 + row;
        h = h * 31 + column;
        h = h * 31 + firstRow;
        h = h * 31 + firstColumn;
        h = h * 31 + lastRow;
        h = h * 31 + lastColumn;
        h = h * 31 + color;
        h = h * 31 + (markers ? 1 : 0);
        return h * 31 + (dataSheet == null ? 0 : dataSheet.hashCode());
    }

    @Override
    public String toString() {
        return "SheetSparkline[" + type + " at " + row + "," + column + " of " + (dataSheet == null ? "" : dataSheet
                + "!") + firstRow + "," + firstColumn + ":" + lastRow + "," + lastColumn + "]";
    }
}
