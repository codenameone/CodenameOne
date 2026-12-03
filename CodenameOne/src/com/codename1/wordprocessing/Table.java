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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An immutable table: a rectangular grid of cells, each holding its own blocks (paragraphs,
/// pictures and nested tables), with optional merged ranges.
///
/// The grid is always rectangular. A merged range keeps its covered cells in the grid; they are
/// simply not shown, so inserting or deleting a row never has to reshape the grid.
public final class Table implements Block {
    /// A rectangular range of cells shown as one, anchored at its top-left cell.
    public static final class Merge {
        /// The anchor row.
        public final int row;

        /// The anchor column.
        public final int column;

        /// The number of rows spanned, at least one.
        public final int rows;

        /// The number of columns spanned, at least one.
        public final int columns;

        /// Creates a merge.
        ///
        /// #### Parameters
        ///
        /// - `row`: the anchor row
        ///
        /// - `column`: the anchor column
        ///
        /// - `rows`: rows spanned
        ///
        /// - `columns`: columns spanned
        public Merge(int row, int column, int rows, int columns) {
            if (row < 0 || column < 0 || rows < 1 || columns < 1 || rows * columns < 2) {
                throw new IllegalArgumentException("Invalid merge");
            }
            this.row = row;
            this.column = column;
            this.rows = rows;
            this.columns = columns;
        }

        /// Whether the range contains a cell.
        ///
        /// #### Parameters
        ///
        /// - `r`: the row
        ///
        /// - `c`: the column
        ///
        /// #### Returns
        ///
        /// true when inside
        public boolean contains(int r, int c) {
            return r >= row && r < row + rows && c >= column && c < column + columns;
        }

        /// Two merges are equal when they cover the same range.
        ///
        /// #### Parameters
        ///
        /// - `o`: the other object
        ///
        /// #### Returns
        ///
        /// true when equal
        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Merge)) {
                return false;
            }
            Merge m = (Merge) o;
            return m.row == row && m.column == column && m.rows == rows && m.columns == columns;
        }

        /// A hash consistent with `equals`.
        ///
        /// #### Returns
        ///
        /// the hash
        @Override
        public int hashCode() {
            return ((row * 31 + column) * 31 + rows) * 31 + columns;
        }
    }

    /// The block id.
    public final String id;

    /// The number of leading rows repeated at the top of every page the table spans.
    public final int headerRows;

    /// The merged ranges, never overlapping.
    public final List<Merge> merges;

    private final List<List<List<Block>>> cells;
    private final int columnCount;
    private final List<Float> widths;
    private final Extras ex;

    // the markup the table was read from; see Paragraph.markup
    MarkupSource markup;

    /// Creates a table.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `cells`: the rows; every row must have the same number of cells and every cell is a list
    /// of blocks. The lists are copied.
    ///
    /// - `merges`: merged ranges, or null for none
    ///
    /// - `headerRows`: the number of header rows
    public Table(String id, List<List<List<Block>>> cells, List<Merge> merges, int headerRows) {
        this(id, cells, merges, headerRows, null, null);
    }

    private Table make(List<List<List<Block>>> c, List<Merge> m, int header, List<Float> w, Extras x) {
        Table t = new Table(id, c, m, header, w, x);
        t.markup = null;
        return t;
    }

    private Table(String id, List<List<List<Block>>> cells, List<Merge> merges, int headerRows,
            List<Float> widths, Extras extras) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("Table id is required");
        }
        if (cells == null || cells.isEmpty() || cells.get(0).isEmpty()) {
            throw new IllegalArgumentException("A table needs at least one cell");
        }
        this.id = id;
        this.columnCount = cells.get(0).size();
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>(cells.size());
        for (int r = 0; r < cells.size(); r++) {
            List<List<Block>> row = cells.get(r);
            if (row.size() != columnCount) {
                throw new IllegalArgumentException("Row " + r + " has " + row.size()
                        + " cells, expected " + columnCount);
            }
            List<List<Block>> copy = new ArrayList<List<Block>>(row.size());
            for (List<Block> cell : row) {
                copy.add(Collections.unmodifiableList(cell == null ? new ArrayList<Block>()
                        : new ArrayList<Block>(cell)));
            }
            rows.add(Collections.unmodifiableList(copy));
        }
        this.cells = Collections.unmodifiableList(rows);
        List<Merge> m = new ArrayList<Merge>();
        if (merges != null) {
            for (Merge merge : merges) {
                if (merge.row + merge.rows > rows.size()
                        || merge.column + merge.columns > columnCount) {
                    throw new IllegalArgumentException("Merge outside the table");
                }
                for (Merge other : m) {
                    if (overlaps(other, merge)) {
                        throw new IllegalArgumentException("Overlapping merges");
                    }
                }
                m.add(merge);
            }
        }
        this.merges = Collections.unmodifiableList(m);
        this.headerRows = Math.max(0, Math.min(rows.size(), headerRows));
        List<Float> w = new ArrayList<Float>();
        if (widths != null && widths.size() == columnCount) {
            for (Float f : widths) {
                float v = f == null ? 0 : f.floatValue();
                if (v <= 0 || Float.isNaN(v) || Float.isInfinite(v)) {
                    throw new IllegalArgumentException("Column widths must be positive");
                }
                w.add(f);
            }
        }
        this.widths = Collections.unmodifiableList(w);
        this.ex = Extras.normalized(extras, rows.size(), columnCount);
    }

    /// The preferred column widths in points, one per column, or an empty list when the
    /// columns share the width equally. A table wider or narrower than the space it is laid
    /// out in keeps the proportions.
    ///
    /// #### Returns
    ///
    /// the widths, unmodifiable
    public List<Float> columnWidths() {
        return widths;
    }

    /// A copy with preferred column widths.
    ///
    /// #### Parameters
    ///
    /// - `points`: one positive width per column, in points; null or empty for equal columns
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withColumnWidths(float... points) {
        if (points == null || points.length == 0) {
            return make(cells, merges, headerRows, null, ex);
        }
        if (points.length != columnCount) {
            throw new IllegalArgumentException("Expected " + columnCount + " widths, got "
                    + points.length);
        }
        List<Float> w = new ArrayList<Float>(points.length);
        for (float f : points) {
            w.add(Float.valueOf(f));
        }
        return make(cells, merges, headerRows, w, ex);
    }

    private static boolean overlaps(Merge a, Merge b) {
        return a.row < b.row + b.rows && b.row < a.row + a.rows
                && a.column < b.column + b.columns && b.column < a.column + a.columns;
    }

    /// The block id.
    ///
    /// #### Returns
    ///
    /// the id
    @Override
    public String id() {
        return id;
    }

    /// The number of rows.
    ///
    /// #### Returns
    ///
    /// the row count
    public int rows() {
        return cells.size();
    }

    /// The number of columns.
    ///
    /// #### Returns
    ///
    /// the column count
    public int columns() {
        return columnCount;
    }

    /// The blocks of one cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// an unmodifiable list
    public List<Block> cell(int row, int column) {
        return cells.get(row).get(column);
    }

    /// The text of one cell without formatting, paragraphs joined by newlines.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the characters
    public String cellText(int row, int column) {
        StringBuilder b = new StringBuilder();
        List<Block> blocks = cell(row, column);
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) {
                b.append('\n');
            }
            Document.appendPlainText(b, blocks.get(i));
        }
        return b.toString();
    }

    /// The merge anchored at a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the merge, or null when none starts there
    public Merge span(int row, int column) {
        for (Merge m : merges) {
            if (m.row == row && m.column == column) {
                return m;
            }
        }
        return null;
    }

    /// Whether a cell is hidden inside a merge anchored elsewhere.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// true when covered
    public boolean covered(int row, int column) {
        for (Merge m : merges) {
            if (m.contains(row, column) && (m.row != row || m.column != column)) {
                return true;
            }
        }
        return false;
    }

    private List<List<List<Block>>> mutableCells() {
        List<List<List<Block>>> out = new ArrayList<List<List<Block>>>(cells.size());
        for (List<List<Block>> row : cells) {
            out.add(new ArrayList<List<Block>>(row));
        }
        return out;
    }

    /// A copy with one cell's blocks replaced.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// - `blocks`: the new contents
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withCell(int row, int column, List<Block> blocks) {
        List<List<List<Block>>> c = mutableCells();
        c.get(row).set(column, blocks);
        return make(c, merges, headerRows, widths, ex);
    }

    /// A copy with different merges.
    ///
    /// #### Parameters
    ///
    /// - `value`: the merges
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withMerges(List<Merge> value) {
        return make(cells, value, headerRows, widths, ex);
    }

    /// A copy with a different number of header rows.
    ///
    /// #### Parameters
    ///
    /// - `value`: the header row count
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withHeaderRows(int value) {
        return make(cells, merges, value, widths, ex);
    }

    /// A copy with a different id; the blocks in the cells keep theirs.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new id
    ///
    /// #### Returns
    ///
    /// the copy
    @Override
    public Table withId(String value) {
        Table t = new Table(value, cells, merges, headerRows, widths, ex);
        t.markup = markup;
        return t;
    }

    /// A copy with a row of empty cells inserted. Merges below move down; a merge the new row
    /// passes through grows by one.
    ///
    /// #### Parameters
    ///
    /// - `at`: the new row's index, 0 to `rows()`
    ///
    /// #### Returns
    ///
    /// the copy
    public Table insertRow(int at) {
        List<List<List<Block>>> c = mutableCells();
        List<List<Block>> row = new ArrayList<List<Block>>(columnCount);
        for (int i = 0; i < columnCount; i++) {
            row.add(new ArrayList<Block>());
        }
        c.add(at, row);
        List<Merge> m = new ArrayList<Merge>();
        for (Merge x : merges) {
            if (x.row >= at) {
                m.add(new Merge(x.row + 1, x.column, x.rows, x.columns));
            } else if (x.row + x.rows > at) {
                m.add(new Merge(x.row, x.column, x.rows + 1, x.columns));
            } else {
                m.add(x);
            }
        }
        return make(c, m, at < headerRows ? headerRows + 1 : headerRows, widths, ex.rowInserted(at, columnCount));
    }

    /// A copy without one row. Merges shrink or disappear with it.
    ///
    /// #### Parameters
    ///
    /// - `at`: the row to delete
    ///
    /// #### Returns
    ///
    /// the copy
    public Table deleteRow(int at) {
        if (cells.size() == 1) {
            throw new IllegalStateException("A table keeps at least one row");
        }
        List<List<List<Block>>> c = mutableCells();
        c.remove(at);
        List<Merge> m = new ArrayList<Merge>();
        for (Merge x : merges) {
            int row = x.row;
            int rows = x.rows;
            if (at < x.row) {
                row--;
            } else if (at < x.row + x.rows) {
                rows--;
            }
            if (rows * x.columns >= 2) {
                m.add(new Merge(row, x.column, rows, x.columns));
            }
        }
        return make(c, m, at < headerRows ? headerRows - 1 : headerRows, widths, ex.rowDeleted(at));
    }

    /// A copy with a column of empty cells inserted.
    ///
    /// #### Parameters
    ///
    /// - `at`: the new column's index, 0 to `columns()`
    ///
    /// #### Returns
    ///
    /// the copy
    public Table insertColumn(int at) {
        List<List<List<Block>>> c = mutableCells();
        for (List<List<Block>> row : c) {
            row.add(at, new ArrayList<Block>());
        }
        List<Merge> m = new ArrayList<Merge>();
        for (Merge x : merges) {
            if (x.column >= at) {
                m.add(new Merge(x.row, x.column + 1, x.rows, x.columns));
            } else if (x.column + x.columns > at) {
                m.add(new Merge(x.row, x.column, x.rows, x.columns + 1));
            } else {
                m.add(x);
            }
        }
        List<Float> w = null;
        if (!widths.isEmpty()) {
            // the new column takes the width of the one it pushes right, as Word inserts left
            w = new ArrayList<Float>(widths);
            w.add(at, widths.get(Math.min(at, widths.size() - 1)));
        }
        return make(c, m, headerRows, w, ex.columnInserted(at));
    }

    /// A copy without one column.
    ///
    /// #### Parameters
    ///
    /// - `at`: the column to delete
    ///
    /// #### Returns
    ///
    /// the copy
    public Table deleteColumn(int at) {
        if (columnCount == 1) {
            throw new IllegalStateException("A table keeps at least one column");
        }
        List<List<List<Block>>> c = mutableCells();
        for (List<List<Block>> row : c) {
            row.remove(at);
        }
        List<Merge> m = new ArrayList<Merge>();
        for (Merge x : merges) {
            int column = x.column;
            int columns = x.columns;
            if (at < x.column) {
                column--;
            } else if (at < x.column + x.columns) {
                columns--;
            }
            if (columns * x.rows >= 2) {
                m.add(new Merge(x.row, column, x.rows, columns));
            }
        }
        List<Float> w = null;
        if (!widths.isEmpty()) {
            w = new ArrayList<Float>(widths);
            w.remove(at);
        }
        return make(c, m, headerRows, w, ex.columnDeleted(at));
    }

    // ------------------------------------------------------------------ formatting

    /// `look()` flag: the first row gets the style's header formatting.
    public static final int LOOK_FIRST_ROW = 0x20;

    /// `look()` flag: the last row gets the style's total formatting.
    public static final int LOOK_LAST_ROW = 0x40;

    /// `look()` flag: the first column gets the style's emphasis.
    public static final int LOOK_FIRST_COLUMN = 0x80;

    /// `look()` flag: the last column gets the style's emphasis.
    public static final int LOOK_LAST_COLUMN = 0x100;

    /// `look()` flag: rows are not banded.
    public static final int LOOK_NO_ROW_BANDS = 0x200;

    /// `look()` flag: columns are not banded.
    public static final int LOOK_NO_COLUMN_BANDS = 0x400;

    /// The look a new table has, as Word gives one: header row, first column, banded rows.
    public static final int LOOK_DEFAULT = LOOK_FIRST_ROW | LOOK_FIRST_COLUMN | LOOK_NO_COLUMN_BANDS;

    /// The built-in table styles a table can name, by their Word style ids. A style paints the
    /// header row, the banded rows and the first column, as `look()` asks.
    private static final String[] STYLE_NAMES = {"TableGrid", "PlainTable1", "GridTable1Light",
        "GridTable4-Accent1", "GridTable4-Accent2", "GridTable5Dark-Accent1", "ListTable3-Accent6",
        "LightShading-Accent1"};

    // header fill, band fill, first column fill; -1 for none. Headers stay light enough for
    // the text's own color to read on them.
    private static final int[][] STYLE_COLORS = {
        {-1, -1, -1},
        {0xf2f2f2, 0xf2f2f2, -1},
        {0xd9d9d9, -1, -1},
        {0x8eaadb, 0xd9e2f3, -1},
        {0xf4b083, 0xfbe4d5, -1},
        {0x8eaadb, 0xb4c6e7, 0xb4c6e7},
        {0xa8d08d, 0xe2efd9, -1},
        {0xbdd6ee, 0xdeeaf6, -1}};

    /// The style ids `withStyle` knows how to paint.
    ///
    /// #### Returns
    ///
    /// a fresh array of style ids
    public static String[] builtInStyles() {
        String[] out = new String[STYLE_NAMES.length];
        System.arraycopy(STYLE_NAMES, 0, out, 0, out.length);
        return out;
    }

    /// The fill one cell gets from the table's style and look, or -1 for none. An explicit
    /// shading on the cell wins over this.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// an 0xRRGGBB color or -1
    public int styleFill(int row, int column) {
        int[] c = styleColors();
        if (c == null) {
            return -1;
        }
        int body = Math.max(headerRows, (ex.look & LOOK_FIRST_ROW) != 0 ? 1 : 0);
        if (row < body && (ex.look & LOOK_FIRST_ROW) != 0) {
            return c[0];
        }
        if (column == 0 && (ex.look & LOOK_FIRST_COLUMN) != 0 && c[2] >= 0) {
            return c[2];
        }
        if ((ex.look & LOOK_NO_ROW_BANDS) == 0 && ((row - body) & 1) == 0) {
            return c[1];
        }
        if ((ex.look & LOOK_NO_COLUMN_BANDS) == 0 && (column & 1) == 0) {
            return c[1];
        }
        return -1;
    }

    private int[] styleColors() {
        if (ex.custom != null) {
            return ex.custom;
        }
        for (int i = 0; i < STYLE_NAMES.length; i++) {
            if (STYLE_NAMES[i].equals(ex.style)) {
                return STYLE_COLORS[i];
            }
        }
        return null;
    }

    /// How one cell is drawn: its shading, its borders, where its content sits and how far it
    /// is kept from the edges.
    public static final class CellFormat {
        /// Content at the top of the cell.
        public static final int TOP = 0;

        /// Content centred vertically.
        public static final int CENTER = 1;

        /// Content at the bottom of the cell.
        public static final int BOTTOM = 2;

        /// No shading, the table's own borders, content at the top and the default margin.
        public static final CellFormat DEFAULT = new CellFormat(-1, -1, 0, TOP, -1);

        /// The background as 0xRRGGBB, or -1 for none.
        public final int shading;

        /// The border width in points: -1 for the table's default border, 0 for none.
        public final float borderWidth;

        /// The border color as 0xRRGGBB, used when `borderWidth` is positive.
        public final int borderColor;

        /// `TOP`, `CENTER` or `BOTTOM`.
        public final int verticalAlign;

        /// The margin on every side in points, or -1 for the default.
        public final float margin;

        /// Text running across, the default.
        public static final int HORIZONTAL = 0;

        /// Text running top to bottom, turned a quarter clockwise; lines stack right to left.
        public static final int TOP_TO_BOTTOM = 1;

        /// Text running bottom to top, turned a quarter counterclockwise; lines stack left to
        /// right.
        public static final int BOTTOM_TO_TOP = 2;

        /// The direction the cell's text runs: `HORIZONTAL`, `TOP_TO_BOTTOM` or `BOTTOM_TO_TOP`.
        public final int textDirection;

        // the children of an OpenDocument style:table-cell-properties the model does not hold
        // (a background picture), as markup the OpenDocument writer puts back; "" when none
        final String odfChildren;
        // the OpenDocument data style the cell's style names (style:data-style-name) and its
        // markup as the file gave it; both null when none
        final String odfDataStyleName;
        final String odfDataStyle;
        // the properties (w:sdtPr, and w:sdtEndPr when present) of a Word content control
        // wrapping the cell itself inside its row, as written; null when none. A control nested
        // inside it follows after NESTED_SDT, its own properties after that.
        final String docxWrapper;

        /// What separates the properties of a content control around a cell from those of one
        /// nested inside it, in docxWrapper.
        static final String NESTED_SDT = "<w:sdtContent><w:sdt>";

        /// Creates a cell format.
        ///
        /// #### Parameters
        ///
        /// - `shading`: 0xRRGGBB or -1
        ///
        /// - `borderWidth`: points; -1 default, 0 none
        ///
        /// - `borderColor`: 0xRRGGBB
        ///
        /// - `verticalAlign`: `TOP`, `CENTER` or `BOTTOM`
        ///
        /// - `margin`: points or -1
        public CellFormat(int shading, float borderWidth, int borderColor, int verticalAlign, float margin) {
            this(shading, borderWidth, borderColor, verticalAlign, margin, HORIZONTAL);
        }

        private CellFormat(int shading, float borderWidth, int borderColor, int verticalAlign, float margin,
                int textDirection) {
            this(shading, borderWidth, borderColor, verticalAlign, margin, textDirection, "", null, null, null);
        }

        private CellFormat(int shading, float borderWidth, int borderColor, int verticalAlign, float margin,
                int textDirection, String odfChildren, String dataStyleName, String dataStyle,
                String docxWrapper) {
            this.docxWrapper = docxWrapper;
            this.odfChildren = odfChildren == null ? "" : odfChildren;
            this.odfDataStyleName = dataStyleName == null || dataStyle == null ? null : dataStyleName;
            this.odfDataStyle = this.odfDataStyleName == null ? null : dataStyle;
            this.textDirection = textDirection == TOP_TO_BOTTOM || textDirection == BOTTOM_TO_TOP
                    ? textDirection : HORIZONTAL;
            this.shading = shading < 0 ? -1 : shading & 0xffffff;
            this.borderWidth = borderWidth < 0 || Float.isNaN(borderWidth) ? -1 : Math.min(12, borderWidth);
            this.borderColor = this.borderWidth > 0 ? borderColor & 0xffffff : 0;
            this.verticalAlign = verticalAlign == CENTER || verticalAlign == BOTTOM ? verticalAlign : TOP;
            this.margin = margin < 0 || Float.isNaN(margin) ? -1 : Math.min(72, margin);
        }

        /// A copy with another shading.
        ///
        /// #### Parameters
        ///
        /// - `value`: 0xRRGGBB or -1
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withShading(int value) {
            // a new fill replaces a background picture the file gave, so that markup goes
            CellFormat n = new CellFormat(value, borderWidth, borderColor, verticalAlign, margin, textDirection, "",
                    odfDataStyleName, odfDataStyle, docxWrapper);
            n.writingMode = writingMode;
            // the borders are untouched by a fill
            n.docxBorders = docxBorders;
            return n;
        }

        /// A copy with other borders.
        ///
        /// #### Parameters
        ///
        /// - `width`: points; -1 default, 0 none
        ///
        /// - `color`: 0xRRGGBB
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withBorder(float width, int color) {
            return keepShd(new CellFormat(shading, width, color, verticalAlign, margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
        }

        /// A copy with another vertical alignment.
        ///
        /// #### Parameters
        ///
        /// - `value`: `TOP`, `CENTER` or `BOTTOM`
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withVerticalAlign(int value) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, value, margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
        }

        /// A copy with another margin.
        ///
        /// #### Parameters
        ///
        /// - `value`: points or -1
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withMargin(float value) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign, value, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
        }

        /// A copy whose text runs another way.
        ///
        /// #### Parameters
        ///
        /// - `value`: `HORIZONTAL`, `TOP_TO_BOTTOM` or `BOTTOM_TO_TOP`
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withTextDirection(int value) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign, margin, value, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
        }

        /// A copy carrying OpenDocument cell property children as markup; see `odfChildren`.
        CellFormat withOdfChildren(String value) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign, margin, textDirection, value,
                    odfDataStyleName, odfDataStyle, docxWrapper));
        }

        /// A copy formatted by an OpenDocument data style; see `odfDataStyle`.
        CellFormat withOdfDataStyle(String name, String markup) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign, margin, textDirection,
                    odfChildren, name, markup, docxWrapper));
        }

        /// A copy wrapped, in a Word row, in a content control with these properties; see
        /// `docxWrapper`.
        CellFormat withDocxWrapper(String value) {
            return keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign, margin, textDirection,
                    odfChildren, odfDataStyleName, odfDataStyle, value));
        }

        // the w:shd of a Word cell as the file wrote it, and the shading it was read as: the
        // writer puts it back while the shading is still that value, so an explicit "auto"
        // fill (which clears a table style's fill), a pattern and a theme fill survive
        String docxShd;
        int docxShdFor = -2;

        /// `n` keeping this format's Word shading markup while its shading is unchanged.
        private CellFormat keepShd(CellFormat n) {
            n.writingMode = writingMode;
            n.docxHideMark = docxHideMark;
            n.docxNoWrap = docxNoWrap;
            n.revision = revision;
            n.docxPrChange = docxPrChange;
            if (docxShd != null && n.shading == docxShdFor) {
                n.docxShd = docxShd;
                n.docxShdFor = docxShdFor;
            }
            if (docxBorders != null && Float.floatToIntBits(n.borderWidth) == Float.floatToIntBits(borderWidth)
                    && n.borderColor == borderColor) {
                n.docxBorders = docxBorders;
            }
            return n;
        }

        // the w:tcBorders of a Word cell as the file wrote it: every side, the inside ones
        // (insideH, insideV) that apply to a merged region and themes included. The model reads
        // one width and colour from it, so the writer puts it back only while those are unchanged
        String docxBorders;

        /// A copy carrying the cell's Word border markup, read as this format's border.
        CellFormat withDocxBorders(String markup) {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.docxBorders = markup;
            return n;
        }

        /// The Word border markup, while the border is the one it was read as; else null.
        String docxBorders() {
            return docxBorders;
        }

        /// A copy carrying the cell's Word shading markup, read as this format's shading.
        CellFormat withDocxShd(String markup) {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.docxShd = markup;
            n.docxShdFor = shading;
            return n;
        }

        // the writing mode a file stated for a horizontal cell ("page", "lr-tb", "rl-tb"...),
        // or null; a property of the cell, not of its content, so no edit makes it stale
        String writingMode;

        /// A copy stating this writing mode for a cell whose text runs horizontally, as
        /// OpenDocument spells it (`page` to follow the page, `lr-tb`, `rl-tb`); a vertical
        /// `textDirection` is written from the direction itself and ignores it.
        ///
        /// #### Parameters
        ///
        /// - `value`: the writing mode, or null for none
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withWritingMode(String value) {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.writingMode = value == null || value.length() == 0 ? null : value;
            return n;
        }

        /// The writing mode stated for this cell; see `withWritingMode`.
        ///
        /// #### Returns
        ///
        /// the writing mode, or null when none was stated
        public String getWritingMode() {
            return writingMode;
        }

        // a Word cell's w:hideMark: an empty cell's paragraph mark takes no height. It only
        // ever applies to a cell that is empty, so it stays true to the cell whatever is edited
        boolean docxHideMark;

        /// A copy that keeps the cell's Word `w:hideMark`.
        CellFormat withDocxHideMark() {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.docxHideMark = true;
            return n;
        }

        // a Word cell's w:noWrap: its text is not wrapped while the table's widths are
        // automatic. A property of the cell, not of its content, so no edit makes it stale
        boolean docxNoWrap;

        /// A copy that keeps the cell's Word `w:noWrap`.
        CellFormat withDocxNoWrap() {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.docxNoWrap = true;
            return n;
        }

        // the cell's tracked property change (Word's w:tcPrChange) as read: the properties the
        // cell had before, written back after its own and resolved like a paragraph's
        String docxPrChange;

        /// A copy with every property a Word `w:tcPr` sets back at its default -- shading,
        /// borders, margins, alignment, direction, the carried Word toggles and shading markup --
        /// keeping the cell's revision and what other formats carry.
        CellFormat withoutCellProperties() {
            CellFormat n = new CellFormat(-1, -1, 0, TOP, -1, HORIZONTAL, odfChildren, odfDataStyleName,
                    odfDataStyle, docxWrapper);
            n.revision = revision;
            return n;
        }

        /// A copy carrying the cell's tracked property change as Word markup, or none (null).
        CellFormat withDocxPrChange(String markup) {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.docxPrChange = markup;
            return n;
        }

        // the cell's own tracked insertion or deletion (Word's w:cellIns / w:cellDel). It rides
        // in the format so it follows the cell through column inserts, deletes and merges
        Revision revision;

        /// The tracked insertion or deletion of this cell: the cell was inserted into, or
        /// deleted from, its row while changes were tracked.
        ///
        /// #### Returns
        ///
        /// the revision, or null when the cell carries none
        public Revision getRevision() {
            return revision;
        }

        /// A copy carrying this tracked insertion or deletion of the cell; see `getRevision`.
        ///
        /// #### Parameters
        ///
        /// - `value`: an insertion or deletion, or null for none
        ///
        /// #### Returns
        ///
        /// the copy
        public CellFormat withRevision(Revision value) {
            CellFormat n = keepShd(new CellFormat(shading, borderWidth, borderColor, verticalAlign,
                    margin, textDirection, odfChildren, odfDataStyleName, odfDataStyle, docxWrapper));
            n.revision = value;
            return n;
        }

        /// The Word shading markup, while the shading is the one it was read as; else null.
        String docxShd() {
            return docxShd != null && docxShdFor == shading ? docxShd : null;
        }

        /// Whether the cell says outright it has no fill, so a table style's fill stays off.
        boolean clearsFill() {
            return shading < 0 && docxShd() != null;
        }

        /// Whether the text runs vertically.
        ///
        /// #### Returns
        ///
        /// true for `TOP_TO_BOTTOM` and `BOTTOM_TO_TOP`
        public boolean isVertical() {
            return textDirection != HORIZONTAL;
        }

        /// Whether this is `DEFAULT`.
        ///
        /// #### Returns
        ///
        /// true when nothing is set
        public boolean isDefault() {
            return equals(DEFAULT);
        }

        /// Equal when every property is.
        ///
        /// #### Parameters
        ///
        /// - `o`: the other object
        ///
        /// #### Returns
        ///
        /// true when equal
        @Override
        public boolean equals(Object o) {
            if (!(o instanceof CellFormat)) {
                return false;
            }
            CellFormat f = (CellFormat) o;
            return shading == f.shading && Float.compare(borderWidth, f.borderWidth) == 0
                    && borderColor == f.borderColor && verticalAlign == f.verticalAlign
                    && Float.compare(margin, f.margin) == 0 && textDirection == f.textDirection
                    && odfChildren.equals(f.odfChildren) && same(odfDataStyle, f.odfDataStyle)
                    && same(odfDataStyleName, f.odfDataStyleName) && same(docxWrapper, f.docxWrapper)
                    && same(docxPrChange, f.docxPrChange)
                    && (revision == null ? f.revision == null
                    : f.revision != null && same(revision.id, f.revision.id)
                    && same(revision.kind, f.revision.kind));
        }

        private static boolean same(String a, String b) {
            return a == null ? b == null : a.equals(b);
        }

        /// A hash consistent with `equals`.
        ///
        /// #### Returns
        ///
        /// the hash
        @Override
        public int hashCode() {
            return ((shading * 31 + Float.floatToIntBits(borderWidth)) * 31 + borderColor) * 31
                    + verticalAlign * 7 + Float.floatToIntBits(margin) + textDirection * 131
                    + odfChildren.hashCode();
        }
    }

    // the formatting beyond the grid, kept together so every copy carries it
    private static final class Extras {
        List<List<CellFormat>> formats;
        List<Float> heights;
        // per row, the row properties a file gave that the model does not hold, as markup of
        // that file's format; null when no row has any
        List<String> rowMarkup;
        // per row, the row's own tracked insertion or deletion (null for none); null when no
        // row has any
        List<Revision> rowRevisions;
        // per row, an OpenDocument row's properties element as read, after the height it held
        List<String> odtRowMarkup;
        // per row, the row-level content control (w:sdt) around it as read: an id naming the
        // control, a line feed and its w:sdtPr/w:sdtEndPr markup; empty for none. Rows sharing
        // one entry are written inside one control. Null when no row has any.
        List<String> rowWrap;
        // per row, the grid columns skipped before its first cell (w:gridBefore) and the
        // w:wBefore element as read; null when no row skips any
        List<Integer> before;
        List<String> beforeWidth;
        String style = "";
        int look = LOOK_DEFAULT;
        String caption = "";
        String description = "";
        boolean rtl;
        int[] custom;
        String propMarkup = "";
        // an OpenDocument table style's properties and each column's, as read
        String odtProps = "";
        String[] odtColumns;
        boolean odtColumnGroup;
        // w:tblLook as read, and the look it stood for: repeated only while that look holds
        String lookMarkup = "";
        int lookMarkupFor = -1;
        // Word's w:tblGridChange as read, and the widths it was read beside: repeated only
        // while the grid still has those widths
        String gridChange = "";
        List<Float> gridChangeFor;
        // the table's tracked property change (a Word w:tblPrChange) and the properties it was
        // read beside: kept while the style, look and carried properties are those
        String propChange = "";
        String propChangeFor = "";

        Extras copy() {
            Extras x = new Extras();
            x.formats = new ArrayList<List<CellFormat>>();
            for (List<CellFormat> row : formats) {
                x.formats.add(new ArrayList<CellFormat>(row));
            }
            x.heights = new ArrayList<Float>(heights);
            x.rowMarkup = rowMarkup == null ? null : new ArrayList<String>(rowMarkup);
            x.rowRevisions = rowRevisions == null ? null : new ArrayList<Revision>(rowRevisions);
            x.odtRowMarkup = odtRowMarkup == null ? null : new ArrayList<String>(odtRowMarkup);
            x.rowWrap = rowWrap == null ? null : new ArrayList<String>(rowWrap);
            x.before = before == null ? null : new ArrayList<Integer>(before);
            x.beforeWidth = beforeWidth == null ? null : new ArrayList<String>(beforeWidth);
            x.style = style;
            x.look = look;
            x.caption = caption;
            x.description = description;
            x.rtl = rtl;
            x.custom = custom;
            x.propMarkup = propMarkup;
            x.odtProps = odtProps;
            x.odtColumns = odtColumns;
            x.odtColumnGroup = odtColumnGroup;
            x.lookMarkup = lookMarkup;
            x.lookMarkupFor = lookMarkupFor;
            x.gridChange = gridChange;
            x.gridChangeFor = gridChangeFor;
            x.propChange = propChange;
            x.propChangeFor = propChangeFor;
            return x;
        }

        /// The tracked property changes (`w:trPrChange`) among the rows' carried markup, so
        /// that resolving one is an edit.
        private static String rowChanges(List<String> markup) {
            if (markup == null) {
                return "";
            }
            StringBuilder b = new StringBuilder();
            for (int r = 0; r < markup.size(); r++) {
                String m = markup.get(r);
                int at = m == null ? -1 : m.indexOf("<w:trPrChange");
                if (at >= 0) {
                    b.append(r).append(':').append(m.substring(at)).append('|');
                }
            }
            return b.toString();
        }

        static Extras normalized(Extras in, int rows, int cols) {
            Extras x = new Extras();
            if (in != null) {
                x.style = in.style == null ? "" : in.style;
                x.look = in.look & 0x7e0;
                x.caption = in.caption == null ? "" : in.caption;
                x.description = in.description == null ? "" : in.description;
                x.rtl = in.rtl;
                x.custom = in.custom;
                x.propMarkup = in.propMarkup;
                x.odtProps = in.odtProps == null ? "" : in.odtProps;
                x.odtColumns = in.odtColumns;
                x.odtColumnGroup = in.odtColumnGroup;
                x.lookMarkup = in.lookMarkup;
                x.lookMarkupFor = in.lookMarkupFor;
                x.gridChange = in.gridChange == null ? "" : in.gridChange;
                x.gridChangeFor = in.gridChangeFor;
                x.propChange = in.propChange == null ? "" : in.propChange;
                x.propChangeFor = in.propChangeFor == null ? "" : in.propChangeFor;
            }
            List<List<CellFormat>> f = new ArrayList<List<CellFormat>>(rows);
            List<Float> h = new ArrayList<Float>(rows);
            for (int r = 0; r < rows; r++) {
                List<CellFormat> row = new ArrayList<CellFormat>(cols);
                for (int c = 0; c < cols; c++) {
                    CellFormat v = null;
                    if (in != null && in.formats != null && r < in.formats.size() && c < in.formats.get(r).size()) {
                        v = in.formats.get(r).get(c);
                    }
                    row.add(v == null ? CellFormat.DEFAULT : v);
                }
                f.add(Collections.unmodifiableList(row));
                Float v = null;
                if (in != null && in.heights != null && r < in.heights.size()) {
                    v = in.heights.get(r);
                }
                float fv = v == null ? 0 : v.floatValue();
                h.add(Float.valueOf(fv > 0 && !Float.isInfinite(fv) ? Math.min(fv, 1584) : 0));
            }
            x.formats = Collections.unmodifiableList(f);
            x.heights = Collections.unmodifiableList(h);
            if (in != null && in.rowMarkup != null) {
                List<String> m = new ArrayList<String>(rows);
                for (int r = 0; r < rows; r++) {
                    m.add(r < in.rowMarkup.size() ? in.rowMarkup.get(r) : "");
                }
                x.rowMarkup = m;
            }
            if (in != null && in.rowRevisions != null) {
                List<Revision> rv = new ArrayList<Revision>(rows);
                for (int r = 0; r < rows; r++) {
                    rv.add(r < in.rowRevisions.size() ? in.rowRevisions.get(r) : null);
                }
                x.rowRevisions = rv;
            }
            if (in != null && in.before != null && in.beforeWidth != null) {
                List<Integer> bn = new ArrayList<Integer>(rows);
                List<String> bw = new ArrayList<String>(rows);
                for (int r = 0; r < rows; r++) {
                    boolean has = r < in.before.size() && r < in.beforeWidth.size();
                    bn.add(has ? in.before.get(r) : Integer.valueOf(0));
                    bw.add(has ? in.beforeWidth.get(r) : "");
                }
                x.before = bn;
                x.beforeWidth = bw;
            }
            if (in != null && in.odtRowMarkup != null) {
                List<String> m = new ArrayList<String>(rows);
                for (int r = 0; r < rows; r++) {
                    m.add(r < in.odtRowMarkup.size() ? in.odtRowMarkup.get(r) : "");
                }
                x.odtRowMarkup = m;
            }
            if (in != null && in.rowWrap != null) {
                List<String> m = new ArrayList<String>(rows);
                for (int r = 0; r < rows; r++) {
                    m.add(r < in.rowWrap.size() ? in.rowWrap.get(r) : "");
                }
                x.rowWrap = m;
            }
            return x;
        }

        Extras rowInserted(int at, int cols) {
            Extras x = copy();
            List<CellFormat> row = new ArrayList<CellFormat>();
            for (int c = 0; c < cols; c++) {
                // a new row is formatted like the one it is inserted beside, as Word does
                List<CellFormat> near = formats.isEmpty() ? null : formats.get(Math.max(0, Math.min(at, formats.size()) - 1));
                row.add(near == null ? CellFormat.DEFAULT : near.get(c));
            }
            x.formats.add(at, row);
            x.heights.add(at, Float.valueOf(0));
            if (x.rowMarkup != null) {
                x.rowMarkup.add(Math.min(at, x.rowMarkup.size()), "");
            }
            if (x.rowRevisions != null) {
                x.rowRevisions.add(Math.min(at, x.rowRevisions.size()), null);
            }
            if (x.before != null && x.beforeWidth != null) {
                x.before.add(Math.min(at, x.before.size()), Integer.valueOf(0));
                x.beforeWidth.add(Math.min(at, x.beforeWidth.size()), "");
            }
            if (x.odtRowMarkup != null) {
                x.odtRowMarkup.add(Math.min(at, x.odtRowMarkup.size()), "");
            }
            if (x.rowWrap != null) {
                // a new row is outside any control: a control holds the rows it was read with
                x.rowWrap.add(Math.min(at, x.rowWrap.size()), "");
            }
            return x;
        }

        Extras rowDeleted(int at) {
            Extras x = copy();
            x.formats.remove(at);
            x.heights.remove(at);
            if (x.rowMarkup != null && at < x.rowMarkup.size()) {
                x.rowMarkup.remove(at);
            }
            if (x.rowRevisions != null && at < x.rowRevisions.size()) {
                x.rowRevisions.remove(at);
            }
            if (x.before != null && at < x.before.size()) {
                x.before.remove(at);
            }
            if (x.beforeWidth != null && at < x.beforeWidth.size()) {
                x.beforeWidth.remove(at);
            }
            if (x.odtRowMarkup != null && at < x.odtRowMarkup.size()) {
                x.odtRowMarkup.remove(at);
            }
            if (x.rowWrap != null && at < x.rowWrap.size()) {
                x.rowWrap.remove(at);
            }
            return x;
        }

        Extras columnInserted(int at) {
            Extras x = copy();
            for (List<CellFormat> row : x.formats) {
                row.add(at, row.get(Math.max(0, Math.min(at, row.size()) - 1)));
            }
            return x;
        }

        Extras columnDeleted(int at) {
            Extras x = copy();
            for (List<CellFormat> row : x.formats) {
                row.remove(at);
            }
            return x;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Extras)) {
                return false;
            }
            Extras e = (Extras) o;
            return look == e.look && rtl == e.rtl && java.util.Arrays.equals(custom, e.custom)
                    && style.equals(e.style) && caption.equals(e.caption)
                    && description.equals(e.description) && heights.equals(e.heights)
                    && formats.equals(e.formats) && propChange.equals(e.propChange)
                    && rowChanges(rowMarkup).equals(rowChanges(e.rowMarkup));
        }

        @Override
        public int hashCode() {
            return style.hashCode() * 31 + look;
        }
    }

    /// How one cell is drawn.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the cell's format, `CellFormat.DEFAULT` when none was set
    public CellFormat cellFormat(int row, int column) {
        return ex.formats.get(row).get(column);
    }

    /// A copy with one cell drawn differently.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// - `format`: the format; null for the default
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withCellFormat(int row, int column, CellFormat format) {
        Extras x = ex.copy();
        x.formats.get(row).set(column, format == null ? CellFormat.DEFAULT : format);
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy with every cell's format and every row's height at once, for readers; rows or
    /// cells missing from the lists keep the defaults.
    Table withFormatting(List<List<CellFormat>> formats, List<Float> heights) {
        Extras x = ex.copy();
        x.formats = formats;
        x.heights = heights;
        return make(cells, merges, headerRows, widths, x);
    }

    /// The exact height of a row in points, or 0 when it grows to fit its content.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// #### Returns
    ///
    /// the height
    public float rowHeight(int row) {
        return ex.heights.get(row).floatValue();
    }

    /// A copy with a row given a minimum height; the row still grows for content that needs more.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `points`: the height, or 0 to fit the content
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withRowHeight(int row, float points) {
        Extras x = ex.copy();
        x.heights.set(row, Float.valueOf(Math.max(0, points)));
        return make(cells, merges, headerRows, widths, x);
    }

    /// The table style id, or an empty string for none.
    ///
    /// #### Returns
    ///
    /// the style id
    public String style() {
        return ex.style;
    }

    /// A copy that names a table style.
    ///
    /// #### Parameters
    ///
    /// - `value`: a style id, one of `builtInStyles()` to be painted; null or empty for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withStyle(String value) {
        Extras x = ex.copy();
        x.style = value == null ? "" : value;
        x.custom = null;
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy that names a custom table style, painted with its own colors instead of a
    /// built-in style's. Pass -1 for a part the style leaves unfilled.
    ///
    /// #### Parameters
    ///
    /// - `name`: the style name; null or empty removes the style altogether
    ///
    /// - `header`: the header row fill, 0xRRGGBB or -1
    ///
    /// - `band`: the banded rows and columns fill, or -1
    ///
    /// - `firstColumn`: the first column fill, or -1
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withCustomStyle(String name, int header, int band, int firstColumn) {
        Extras x = ex.copy();
        if (name == null || name.length() == 0) {
            x.style = "";
            x.custom = null;
        } else {
            x.style = name;
            x.custom = new int[] {color(header), color(band), color(firstColumn)};
        }
        return make(cells, merges, headerRows, widths, x);
    }

    private static int color(int v) {
        return v < 0 ? -1 : v & 0xffffff;
    }

    /// The custom style colors as the formats store them, `rrggbb,rrggbb,rrggbb` with `-` for
    /// an unfilled part, or null when the table has no custom style.
    String customStyleSpec() {
        if (ex.custom == null) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                b.append(',');
            }
            int c = ex.custom[i];
            if (c < 0) {
                b.append('-');
            } else {
                String h = Integer.toHexString(c | 0x1000000);
                b.append(h.substring(1));
            }
        }
        return b.toString();
    }

    /// A copy with the custom style colors read back from `customStyleSpec()` and the
    /// direction applied; a missing or damaged spec leaves the style as it is.
    Table withStored(String spec, boolean rightToLeft) {
        Table t = rightToLeft ? withRtl(true) : this;
        if (spec == null || ex.style.length() == 0) {
            return t;
        }
        int[] c = new int[3];
        int part = 0;
        int start = 0;
        for (int i = 0; i <= spec.length() && part < 3; i++) {
            if (i == spec.length() || spec.charAt(i) == ',') {
                c[part++] = hex(spec.substring(start, i));
                start = i + 1;
            }
        }
        if (part != 3) {
            return t;
        }
        return t.withCustomStyle(ex.style, c[0], c[1], c[2]);
    }

    /// An 0xRRGGBB value from six hex digits, or -1.
    static int hex(String s) {
        if (s == null || s.length() != 6) {
            return -1;
        }
        int v = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -1;
            }
            v = v * 16 + d;
        }
        return v;
    }

    /// The colors of the table's custom style, `{header, band, firstColumn}` with -1 for an
    /// unfilled part, or null when the table names no custom style.
    ///
    /// #### Returns
    ///
    /// a fresh array or null
    public int[] customStyleColors() {
        if (ex.custom == null) {
            return null;
        }
        return new int[] {ex.custom[0], ex.custom[1], ex.custom[2]};
    }

    /// True when the columns run right to left, the first column at the right edge.
    ///
    /// #### Returns
    ///
    /// the direction flag
    public boolean rtl() {
        return ex.rtl;
    }

    /// A copy whose columns run the other way.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for right to left
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withRtl(boolean value) {
        Extras x = ex.copy();
        x.rtl = value;
        return make(cells, merges, headerRows, widths, x);
    }

    /// Which parts of the table its style emphasises, as `LOOK_*` flags.
    ///
    /// #### Returns
    ///
    /// the flags
    public int look() {
        return ex.look;
    }

    /// A copy with other style options.
    ///
    /// #### Parameters
    ///
    /// - `flags`: `LOOK_*` flags
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withLook(int flags) {
        Extras x = ex.copy();
        x.look = flags & 0x7e0;
        return make(cells, merges, headerRows, widths, x);
    }

    /// The table's title, for accessibility.
    ///
    /// #### Returns
    ///
    /// the caption, empty for none
    public String caption() {
        return ex.caption;
    }

    /// The table's description, for accessibility.
    ///
    /// #### Returns
    ///
    /// the description, empty for none
    public String description() {
        return ex.description;
    }

    /// A copy carrying table properties a file gave that the model does not hold, as markup
    /// of that file's format a writer puts back.
    Table withPropMarkup(String markup) {
        Extras x = ex.copy();
        x.propMarkup = markup == null ? "" : markup;
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy carrying the source's own look element, repeated by a writer of that format for
    /// as long as the table's look is the one it has now.
    Table withLookMarkup(String markup) {
        Extras x = ex.copy();
        x.lookMarkup = markup == null ? "" : markup;
        x.lookMarkupFor = ex.look;
        return make(cells, merges, headerRows, widths, x);
    }

    /// The look element [#withLookMarkup(String)] gave, or empty once the look changed.
    /// A copy carrying the table's tracked property change (a Word `w:tblPrChange`), kept
    /// while the table's style, look and carried properties stay as they are now.
    Table withPropChange(String markup) {
        Extras x = ex.copy();
        x.propChange = markup == null ? "" : markup;
        x.propChangeFor = propKey();
        return make(cells, merges, headerRows, widths, x);
    }

    /// The tracked change of the table's properties [#withPropChange(String)] gave, or empty
    /// once the style, look or carried properties it was recorded beside changed.
    String propChange() {
        return ex.propChange.length() > 0 && ex.propChangeFor.equals(propKey()) ? ex.propChange : "";
    }

    private String propKey() {
        return ex.style + "|" + ex.look + "|" + ex.propMarkup + "|" + ex.lookMarkup;
    }

    /// A copy carrying the grid's tracked change (a Word `w:tblGridChange`), kept while the
    /// grid's widths stay those it has now; an empty string drops it.
    Table withGridChange(String markup) {
        Extras x = ex.copy();
        x.gridChange = markup == null ? "" : markup;
        x.gridChangeFor = widths == null ? null : new ArrayList<Float>(widths);
        return make(cells, merges, headerRows, widths, x);
    }

    /// The grid's tracked change as read, while the widths are still the ones it was read
    /// beside; else empty.
    String gridChange() {
        if (ex.gridChange.length() == 0) {
            return "";
        }
        boolean same = ex.gridChangeFor == null ? widths == null
                : ex.gridChangeFor.equals(widths);
        return same ? ex.gridChange : "";
    }

    String lookMarkup() {
        return ex.lookMarkupFor == ex.look ? ex.lookMarkup : "";
    }

    /// A copy carrying the OpenDocument table and column properties a file gave, as markup an
    /// OpenDocument writer puts back: `props` the children of the table's style, `columns`
    /// the properties element of each column's style, one entry per column.
    Table withOdtMarkup(String props, String[] columns) {
        Extras x = ex.copy();
        x.odtProps = props == null ? "" : props;
        x.odtColumns = columns == null ? null : (String[]) columns.clone();
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy whose OpenDocument columns were read from a `table:table-columns` group, which
    /// an OpenDocument writer repeats.
    Table withOdtColumnGroup(boolean value) {
        Extras x = ex.copy();
        x.odtColumnGroup = value;
        return make(cells, merges, headerRows, widths, x);
    }

    /// Whether [#withOdtColumnGroup(boolean)] said the columns were grouped.
    boolean odtColumnGroup() {
        return ex.odtColumnGroup;
    }

    /// The table style children [#withOdtMarkup(String, String[])] gave, or empty.
    String odtProps() {
        return ex.odtProps;
    }

    /// The column properties [#withOdtMarkup(String, String[])] gave while the table still
    /// has that many columns, else null.
    String[] odtColumns() {
        String[] c = ex.odtColumns;
        return c != null && c.length == columnCount ? (String[]) c.clone() : null;
    }

    /// A copy carrying, per row, row properties a file gave that the model does not hold, as
    /// markup of that file's format a writer puts back; a row inserted later has none.
    Table withRowMarkup(List<String> markup) {
        Extras x = ex.copy();
        x.rowMarkup = markup == null ? null : new ArrayList<String>(markup);
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy carrying, per row, the row's own tracked insertion or deletion (null entries for
    /// none).
    Table withRowRevisions(List<Revision> revisions) {
        boolean any = false;
        if (revisions != null) {
            for (Revision r : revisions) {
                any |= r != null;
            }
        }
        Extras x = ex.copy();
        x.rowRevisions = any ? new ArrayList<Revision>(revisions) : null;
        return make(cells, merges, headerRows, widths, x);
    }

    /// The tracked insertion or deletion of a whole row: the row was inserted, or deleted,
    /// while changes were tracked.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// #### Returns
    ///
    /// the row's revision, or null when the row carries none
    public Revision getRowRevision(int row) {
        List<Revision> m = ex.rowRevisions;
        return m == null || row < 0 || row >= m.size() ? null : m.get(row);
    }

    /// A copy whose row carries `revision` (null for none).
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `revision`: the row's tracked insertion or deletion, or null
    ///
    /// #### Returns
    ///
    /// the table
    public Table withRowRevision(int row, Revision revision) {
        List<Revision> m = new ArrayList<Revision>();
        for (int r = 0; r < rows(); r++) {
            m.add(r == row ? revision : getRowRevision(r));
        }
        return withRowRevisions(m);
    }

    /// A copy carrying, per row, the OpenDocument row properties element a file gave, each
    /// entry the height it was read with (`OdtWriter`'s length form, empty for none), a line
    /// feed and the element; an empty entry has none. A row inserted later has none.
    Table withOdtRowMarkup(List<String> markup) {
        Extras x = ex.copy();
        x.odtRowMarkup = markup == null ? null : new ArrayList<String>(markup);
        return make(cells, merges, headerRows, widths, x);
    }

    /// A copy carrying, per row, the row-level content controls around it, outermost first:
    /// each an id naming the control, a line feed and its properties markup, the controls
    /// separated by [#ROW_WRAP_LEVEL] (empty for none). The entry belongs to the row, so it
    /// moves with it and goes when the row is deleted; consecutive rows sharing a control are
    /// written inside one, level by level.
    Table withRowWrap(List<String> wrap) {
        Extras x = ex.copy();
        x.rowWrap = wrap == null ? null : new ArrayList<String>(wrap);
        return make(cells, merges, headerRows, widths, x);
    }

    /// Separates the controls of one [#withRowWrap(List)] entry; markup never holds it.
    static final char ROW_WRAP_LEVEL = (char) 1;

    /// The [#withRowWrap(List)] entry for the controls `levels` read around a row.
    static String joinRowWrap(List<StringBuilder> levels) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < levels.size(); i++) {
            if (i > 0) {
                b.append(ROW_WRAP_LEVEL);
            }
            b.append(levels.get(i));
        }
        return b.toString();
    }

    /// The controls of the row's [#withRowWrap(List)] entry, outermost first; none for none.
    List<String> rowWrapLevels(int row) {
        List<String> out = new ArrayList<String>();
        String w = rowWrap(row);
        int at = 0;
        while (at < w.length()) {
            int end = w.indexOf(ROW_WRAP_LEVEL, at);
            if (end < 0) {
                end = w.length();
            }
            out.add(w.substring(at, end));
            at = end + 1;
        }
        return out;
    }

    /// The entry [#withRowWrap(List)] gave the row, or empty.
    String rowWrap(int row) {
        List<String> m = ex.rowWrap;
        return m == null || row < 0 || row >= m.size() ? "" : m.get(row);
    }

    /// The entry [#withOdtRowMarkup(List)] gave the row, or empty.
    String odtRowMarkup(int row) {
        List<String> m = ex.odtRowMarkup;
        return m == null || row < 0 || row >= m.size() ? "" : m.get(row);
    }

    /// A copy carrying, per row, the grid columns a file skipped before the row's first cell
    /// and that file's markup for their width (empty for none). The reader keeps an empty
    /// cell in each skipped column, so the grid stays rectangular; a row inserted later skips
    /// none.
    Table withRowsBefore(List<Integer> skipped, List<String> widthMarkup) {
        Extras x = ex.copy();
        x.before = skipped == null ? null : new ArrayList<Integer>(skipped);
        x.beforeWidth = skipped == null || widthMarkup == null ? null : new ArrayList<String>(widthMarkup);
        if (x.beforeWidth == null) {
            x.before = null;
        }
        return make(cells, merges, headerRows, widths, x);
    }

    /// The grid columns skipped before the row's first cell: no cell is drawn or written in
    /// them. Only the leading columns that are still empty and outside any merge count, so a
    /// skipped column that has since been given content is an ordinary cell again.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// #### Returns
    ///
    /// the number of leading columns the row skips, 0 for none
    public int gridBefore(int row) {
        List<Integer> b = ex.before;
        if (b == null || row < 0 || row >= b.size() || row >= cells.size()) {
            return 0;
        }
        int n = Math.min(b.get(row).intValue(), cells.get(row).size() - 1);
        for (Merge m : merges) {
            if (row >= m.row && row < m.row + m.rows && m.column < n) {
                n = m.column;
            }
        }
        for (int c = 0; c < n; c++) {
            if (!emptyCell(cells.get(row).get(c))) {
                return c;
            }
        }
        return Math.max(0, n);
    }

    private static boolean emptyCell(List<Block> cell) {
        if (cell.isEmpty()) {
            return true;
        }
        return cell.size() == 1 && cell.get(0) instanceof Paragraph
                && ((Paragraph) cell.get(0)).text.length() == 0;
    }

    /// The width markup [#withRowsBefore(List, List)] gave the row, while the row still skips
    /// every column it was read with; empty otherwise.
    String gridBeforeMarkup(int row) {
        List<Integer> b = ex.before;
        List<String> w = ex.beforeWidth;
        if (b == null || w == null || row < 0 || row >= b.size() || row >= w.size()) {
            return "";
        }
        return gridBefore(row) == b.get(row).intValue() ? w.get(row) : "";
    }

    /// The row properties [#withRowMarkup(List)] gave the row, or empty.
    String rowMarkup(int row) {
        List<String> m = ex.rowMarkup;
        return m == null || row < 0 || row >= m.size() ? "" : m.get(row);
    }

    /// The table properties [#withPropMarkup(String)] gave, or empty.
    String propMarkup() {
        return ex.propMarkup;
    }

    /// A copy with alternative text.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title, null for none
    ///
    /// - `text`: the description, null for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Table withAltText(String title, String text) {
        Extras x = ex.copy();
        x.caption = title == null ? "" : title;
        x.description = text == null ? "" : text;
        return make(cells, merges, headerRows, widths, x);
    }

    /// Splits the table before a row: the rows above stay, the rows from `row` on make a second
    /// table. Merges that cross the cut are clipped to each side.
    ///
    /// #### Parameters
    ///
    /// - `row`: the first row of the second table, 1 to `rows() - 1`
    ///
    /// - `newId`: the second table's id
    ///
    /// #### Returns
    ///
    /// the two tables
    public Table[] splitAt(int row, String newId) {
        if (row <= 0 || row >= cells.size()) {
            throw new IllegalArgumentException("Split row out of range");
        }
        Table top = this;
        for (int r = cells.size() - 1; r >= row; r--) {
            top = top.deleteRow(r);
        }
        Table bottom = withId(newId);
        bottom.markup = null;
        for (int r = row - 1; r >= 0; r--) {
            bottom = bottom.deleteRow(r);
        }
        return new Table[] {top, bottom.withHeaderRows(0)};
    }

    /// A copy with one cell removed from its row: the cells to its right move left and an empty
    /// cell fills the end, as Word's "shift cells left".
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the cell to remove
    ///
    /// #### Returns
    ///
    /// the copy
    public Table deleteCellShiftLeft(int row, int column) {
        for (Merge m : merges) {
            if (m.row <= row && row < m.row + m.rows) {
                throw new IllegalStateException("The row has merged cells");
            }
        }
        List<List<List<Block>>> c = mutableCells();
        List<List<Block>> r = c.get(row);
        r.remove(column);
        r.add(new ArrayList<Block>());
        Extras x = ex.copy();
        List<CellFormat> f = x.formats.get(row);
        f.remove(column);
        f.add(CellFormat.DEFAULT);
        return make(c, merges, headerRows, widths, x);
    }

    /// Creates a table whose cells each hold one paragraph of plain text. Paragraph ids are
    /// derived from the table id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the table id
    ///
    /// - `values`: the cell texts, row by row; short rows are padded
    ///
    /// #### Returns
    ///
    /// the table
    public static Table ofText(String id, String[][] values) {
        int cols = 1;
        for (String[] row : values) {
            cols = Math.max(cols, row.length);
        }
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        for (int r = 0; r < Math.max(1, values.length); r++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (int c = 0; c < cols; c++) {
                String v = r < values.length && c < values[r].length ? values[r][c] : "";
                List<Block> cell = new ArrayList<Block>();
                cell.add(new Paragraph(id + "." + r + "." + c, RichText.of(v)));
                row.add(cell);
            }
            rows.add(row);
        }
        return new Table(id, rows, null, 0);
    }

    /// Two tables are equal when their id, cells, merges, header rows and column widths are.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Table)) {
            return false;
        }
        Table t = (Table) o;
        return id.equals(t.id) && headerRows == t.headerRows && merges.equals(t.merges)
                && cells.equals(t.cells) && widths.equals(t.widths) && ex.equals(t.ex);
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return id.hashCode() * 31 + cells.hashCode();
    }
}
