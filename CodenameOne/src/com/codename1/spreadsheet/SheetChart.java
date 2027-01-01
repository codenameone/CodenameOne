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
    /// A line per series with the area under it filled.
    public static final int AREA = 5;
    /// Circles: the first column gives x, then each pair of columns a series of y and the
    /// circles' sizes.
    public static final int BUBBLE = 6;
    /// A line per series around a circle of axes, one axis per category.
    public static final int RADAR = 7;
    /// How many values of the first series fall in each of a run of equal intervals.
    public static final int HISTOGRAM = 8;
    /// Columns for every series but the last, which is a line against an axis of its own on
    /// the right.
    public static final int COMBO = 9;

    /// Series side by side (columns, bars) or each from zero (lines, areas).
    public static final int STANDARD = 0;
    /// Each series on top of the ones before it.
    public static final int STACKED = 1;
    /// Stacked, and every category scaled to a hundred percent.
    public static final int PERCENT_STACKED = 2;

    /// No trendline.
    public static final int TREND_NONE = 0;
    /// The least squares straight line through each series.
    public static final int TREND_LINEAR = 1;
    /// The least squares exponential curve through each series, which takes positive values.
    public static final int TREND_EXPONENTIAL = 2;
    /// The average of each run of `getTrendPeriod` values of each series.
    public static final int TREND_MOVING_AVERAGE = 3;

    private int grouping;
    private int trendline;
    private int trendPeriod = 2;
    private boolean dataLabels;
    private boolean legend = true;
    private boolean secondaryAxis;

    // the sheet the data is on, null for the chart's own
    private String dataSheet;
    // the chart part of the file it came from, for a chart whose series are not the columns of
    // one block: written back while it still says what this chart does
    String xlsxSource;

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
    /// - `type`: `COLUMN`, `BAR`, `LINE`, `PIE`, `SCATTER`, `AREA`, `BUBBLE`, `RADAR`,
    ///   `HISTOGRAM` or `COMBO`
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
        if (type < COLUMN || type > COMBO) {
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
    /// `COLUMN`, `BAR`, `LINE`, `PIE`, `SCATTER`, `AREA`, `BUBBLE`, `RADAR`, `HISTOGRAM` or
    /// `COMBO`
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
        return options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn,
                row, column, rows, columns));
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
        return options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn,
                row, column, rows, columns));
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
        return options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn,
                row, column, rows, columns));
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
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn,
                row, column, rows, columns));
        c.xlsxSource = xlsxSource;
        return c;
    }

    // `c` with this chart's grouping, trendline and data labels
    private SheetChart options(SheetChart c) {
        c.grouping = grouping;
        c.trendline = trendline;
        c.trendPeriod = trendPeriod;
        c.dataLabels = dataLabels;
        c.legend = legend;
        c.secondaryAxis = secondaryAxis;
        c.dataSheet = dataSheet;
        return c;
    }

    /// Whether a `COMBO` chart plots its line series against a secondary value axis.
    ///
    /// #### Returns
    ///
    /// true when the line has its own axis on the right
    public boolean isSecondaryAxis() {
        return secondaryAxis;
    }

    /// A copy whose combo line sits on a secondary value axis, or shares the primary one.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true for a secondary axis
    ///
    /// #### Returns
    ///
    /// the copy
    public SheetChart withSecondaryAxis(boolean shown) {
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.secondaryAxis = shown;
        return c;
    }

    /// How the series of a column, bar, line or area chart sit together.
    ///
    /// #### Returns
    ///
    /// `STANDARD`, `STACKED` or `PERCENT_STACKED`
    public int getGrouping() {
        return grouping;
    }

    /// This chart with its series grouped another way. Only column, bar, line and area
    /// charts stack; the others keep the grouping and draw as they always do.
    ///
    /// #### Parameters
    ///
    /// - `grouping`: `STANDARD`, `STACKED` or `PERCENT_STACKED`
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withGrouping(int grouping) {
        if (grouping < STANDARD || grouping > PERCENT_STACKED) {
            throw new IllegalArgumentException("Not a grouping: " + grouping);
        }
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.grouping = grouping;
        return c;
    }

    /// The trendline drawn through each series.
    ///
    /// #### Returns
    ///
    /// `TREND_NONE`, `TREND_LINEAR`, `TREND_EXPONENTIAL` or `TREND_MOVING_AVERAGE`
    public int getTrendline() {
        return trendline;
    }

    /// How many values a moving average trendline averages.
    ///
    /// #### Returns
    ///
    /// two or more
    public int getTrendPeriod() {
        return trendPeriod;
    }

    /// This chart with a trendline through each series.
    ///
    /// #### Parameters
    ///
    /// - `kind`: `TREND_NONE`, `TREND_LINEAR`, `TREND_EXPONENTIAL` or `TREND_MOVING_AVERAGE`
    ///
    /// - `period`: how many values a moving average averages, two or more; ignored by the
    ///   other kinds
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withTrendline(int kind, int period) {
        if (kind < TREND_NONE || kind > TREND_MOVING_AVERAGE
                || kind == TREND_MOVING_AVERAGE && (period < 2 || period > 255)) {
            throw new IllegalArgumentException("Not a trendline: " + kind + ", " + period);
        }
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.trendline = kind;
        c.trendPeriod = kind == TREND_MOVING_AVERAGE ? period : 2;
        return c;
    }

    /// Whether every point is labelled with its value.
    ///
    /// #### Returns
    ///
    /// true when the values are shown
    public boolean isDataLabels() {
        return dataLabels;
    }

    /// This chart with its values shown on the points, or not.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to label every point with its value
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withDataLabels(boolean shown) {
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.dataLabels = shown;
        return c;
    }

    /// Whether the chart shows a legend naming its series.
    ///
    /// #### Returns
    ///
    /// true when the legend shows; a new chart has one
    public boolean isLegend() {
        return legend;
    }

    /// This chart with its legend shown or hidden.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to show the legend
    ///
    /// #### Returns
    ///
    /// the changed copy
    public SheetChart withLegend(boolean shown) {
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.legend = shown;
        return c;
    }

    /// The sheet the chart's data is on.
    ///
    /// #### Returns
    ///
    /// the name of the sheet, or null when the data is on the chart's own sheet
    public String getDataSheet() {
        return dataSheet;
    }

    /// This chart with its data on another sheet.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name of the sheet, or null for the sheet the chart is on
    ///
    /// #### Returns
    ///
    /// the chart
    public SheetChart withDataSheet(String name) {
        SheetChart c = options(new SheetChart(type, title, firstRow, firstColumn, lastRow, lastColumn, row, column,
                rows, columns));
        c.dataSheet = name;
        return c;
    }

    // the chart, which is on the sheet `own`, after rows or columns are put into that sheet
    // (delta > 0) or taken out at `at`; null when the data went
    SheetChart shifted(String own, boolean byRows, int at, int delta) {
        SheetChart c = this;
        if (dataSheet == null || dataSheet.equalsIgnoreCase(own)) {
            c = withShiftedData(own, byRows, at, delta);
            if (c == null) {
                return null;
            }
        } else if (xlsxSource != null) {
            c = withShiftedSource(own, byRows, at, delta);
        }
        int anchor = byRows ? row : column;
        int place = anchor < at ? anchor : (delta < 0 && anchor < at - delta ? at : anchor + delta);
        place = Math.min(place, byRows ? Node.MAX_ROW : Node.MAX_COL);
        return place == anchor ? c : byRows ? c.withPlace(place, column, rows, columns)
                : c.withPlace(row, place, rows, columns);
    }

    // the chart after rows or columns move on the sheet `edited`, another than its own
    SheetChart dataShifted(String edited, boolean byRows, int at, int delta) {
        if (dataSheet != null && dataSheet.equalsIgnoreCase(edited)) {
            return withShiftedData(edited, byRows, at, delta);
        }
        return xlsxSource == null ? this : withShiftedSource(edited, byRows, at, delta);
    }

    // the chart with the formulas of the part it is kept as following the edit, its own block
    // being on a sheet that was not edited
    private SheetChart withShiftedSource(String edited, boolean byRows, int at, int delta) {
        String next = rewritten(null, edited, null, byRows, at, delta);
        return next.equals(xlsxSource) ? this : sourced(withDataSheet(dataSheet), next);
    }

    private SheetChart withShiftedData(String edited, boolean byRows, int at, int delta) {
        int[] moved = byRows ? shiftSpan(firstRow, lastRow, at, delta, Node.MAX_ROW)
                : shiftSpan(firstColumn, lastColumn, at, delta, Node.MAX_COL);
        if (moved == null) {
            // its block went; a chart kept as written may have series elsewhere
            return xlsxSource == null ? null : XlsxReader.chartOfSource(sourced(withDataSheet(dataSheet),
                    rewritten(null, edited, null, byRows, at, delta)));
        }
        if (moved[0] == (byRows ? firstRow : firstColumn) && moved[1] == (byRows ? lastRow : lastColumn)) {
            // the part it is kept as may name other cells, its title's or another series'
            return xlsxSource == null ? this : withShiftedSource(edited, byRows, at, delta);
        }
        SheetChart c = byRows ? withData(moved[0], firstColumn, moved[1], lastColumn)
                : withData(firstRow, moved[0], lastRow, moved[1]);
        return sourced(c, rewritten(null, edited, null, byRows, at, delta));
    }

    // this chart as read, with its data on the sheet it is on
    SheetChart onOwnSheet() {
        return sourced(withDataSheet(null), xlsxSource);
    }

    SheetChart sourced(SheetChart c, String source) {
        c.xlsxSource = source;
        c.xlsxAnchorKind = xlsxAnchorKind;
        c.xlsxAnchorHead = xlsxAnchorHead;
        c.xlsxAnchorPlace = xlsxAnchorPlace;
        return c;
    }

    // the chart after the sheet `old` is called `next`
    SheetChart renamed(Workbook book, String old, String next) {
        boolean mine = dataSheet != null && dataSheet.equalsIgnoreCase(old);
        if (!mine && xlsxSource == null) {
            return this;
        }
        return sourced(withDataSheet(mine ? next : dataSheet), rewritten(book, old, next, false, 0, 0));
    }

    // the file's chart part with each of its formulas following a rename, or a move of cells
    // when `next` is null
    private String rewritten(Workbook book, String sheet, String next, boolean byRows, int at, int delta) {
        if (xlsxSource == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(xlsxSource.length() + 32);
        int done = 0;
        for (int i = xlsxSource.indexOf("f>"); i > 0; i = xlsxSource.indexOf("f>", i + 2)) {
            int open = i - 1;
            while (open > 0 && "<>/ \t\r\n\"'=".indexOf(xlsxSource.charAt(open)) < 0) {
                open--;
            }
            int end = xlsxSource.indexOf('<', i);
            if (xlsxSource.charAt(open) != '<' || open != i - 1 && xlsxSource.charAt(i - 1) != ':' || end < 0) {
                continue;
            }
            Node n;
            try {
                n = FormulaParser.parse(XlsxReader.unescapeXml(xlsxSource.substring(i + 2, end)), false);
            } catch (FormulaSyntaxException e) {
                continue;
            }
            if (next != null) {
                book.renameRefs(n, sheet, next, 0);
            } else {
                n = FormulaParser.restructure(n, false, sheet, byRows, at, delta);
            }
            String text = FormulaParser.print(n, false).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            out.append(xlsxSource.substring(done, i + 2)).append(text);
            done = end;
        }
        return out.append(xlsxSource.substring(done)).toString();
    }

    // null when nothing of the span is left, taken out or pushed past `max`, the last line there is
    static int[] shiftSpan(int first, int last, int at, int delta, int max) {
        if (delta > 0) {
            int from = first >= at ? first + delta : first;
            return from > max ? null : new int[] {from, Math.min(max, last >= at ? last + delta : last)};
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
                && columns == c.columns && grouping == c.grouping && trendline == c.trendline
                && trendPeriod == c.trendPeriod && dataLabels == c.dataLabels && legend == c.legend
                && secondaryAxis == c.secondaryAxis
                && same(title, c.title) && same(dataSheet, c.dataSheet) && same(xlsxSource, c.xlsxSource);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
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
        h = h * 31 + grouping;
        h = h * 31 + trendline * 256 + trendPeriod;
        h = h * 31 + (dataLabels ? 1 : 0) + (legend ? 2 : 0) + (secondaryAxis ? 4 : 0);
        h = h * 31 + (dataSheet == null ? 0 : dataSheet.hashCode());
        return h * 31 + (title == null ? 0 : title.hashCode());
    }

    @Override
    public String toString() {
        return "SheetChart[type=" + type + ", data=" + firstRow + "," + firstColumn + ":" + lastRow + "," + lastColumn
                + ", at=" + row + "," + column + ", size=" + rows + "x" + columns + ", title=" + title
                + (dataSheet == null ? "" : ", on=" + dataSheet) + "]";
    }
}
