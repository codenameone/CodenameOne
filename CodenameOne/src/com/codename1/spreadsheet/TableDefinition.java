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

import java.util.ArrayList;
import java.util.List;

/// An Excel table (a "list object"): a named range of a sheet with a header row, column
/// names, an optional auto filter and a table style. Read from and written to the
/// `xl/tables/tableN.xml` parts of an XLSX file, and kept on its sheet by
/// [Sheet#setTables(List)].
public final class TableDefinition {
    private final String name;
    private final int firstRow;
    private final int firstColumn;
    private final int lastRow;
    private final int lastColumn;
    private boolean headerRow = true;
    private boolean autoFilter = true;
    private String styleName = "TableStyleMedium2";
    private boolean rowStripes = true;
    private final List<String> columnNames = new ArrayList<String>();
    /// How many rows at the end are totals, as a file has them: 0 or 1.
    int totalsRows;
    // what a file says of each column and this class has no method for, kept for the save
    private final List<Column> columns = new ArrayList<Column>();

    /// What a file says of a column: its total, the formula of its cells and its filter.
    static final class Column {
        String totalLabel;
        String totalFunction;
        String totalFormula;
        String formula;
        /// The filterColumn element as written.
        String filter;
    }

    Column column(int index) {
        while (columns.size() <= index) {
            columns.add(new Column());
        }
        return columns.get(index);
    }

    /// A table over the given cells, zero based and inclusive; with a header row, the first
    /// row is the header.
    ///
    /// #### Parameters
    ///
    /// - `name`: the table name, which a formula names it by
    ///
    /// - `firstRow`: the top row
    ///
    /// - `firstColumn`: the left column
    ///
    /// - `lastRow`: the bottom row
    ///
    /// - `lastColumn`: the right column
    public TableDefinition(String name, int firstRow, int firstColumn, int lastRow, int lastColumn) {
        if (name == null || name.length() == 0) {
            throw new IllegalArgumentException("A table needs a name");
        }
        if (firstRow < 0 || firstColumn < 0 || lastRow < firstRow || lastColumn < firstColumn) {
            throw new IllegalArgumentException("Not a table range");
        }
        this.name = name;
        this.firstRow = firstRow;
        this.firstColumn = firstColumn;
        this.lastRow = lastRow;
        this.lastColumn = lastColumn;
    }

    /// The table name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The top row, the header's when there is one.
    ///
    /// #### Returns
    ///
    /// the zero based row
    public int getFirstRow() {
        return firstRow;
    }

    /// The left column.
    ///
    /// #### Returns
    ///
    /// the zero based column
    public int getFirstColumn() {
        return firstColumn;
    }

    /// The bottom row.
    ///
    /// #### Returns
    ///
    /// the zero based row
    public int getLastRow() {
        return lastRow;
    }

    /// The right column.
    ///
    /// #### Returns
    ///
    /// the zero based column
    public int getLastColumn() {
        return lastColumn;
    }

    /// Whether the first row is a header.
    ///
    /// #### Returns
    ///
    /// true with a header row
    public boolean hasHeaderRow() {
        return headerRow;
    }

    /// Sets whether the first row is a header.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a header row
    ///
    /// #### Returns
    ///
    /// this table
    public TableDefinition headerRow(boolean value) {
        headerRow = value;
        return this;
    }

    /// Whether the header shows filter buttons.
    ///
    /// #### Returns
    ///
    /// true with an auto filter
    public boolean hasAutoFilter() {
        return autoFilter;
    }

    /// Sets whether the header shows filter buttons.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for an auto filter
    ///
    /// #### Returns
    ///
    /// this table
    public TableDefinition autoFilter(boolean value) {
        autoFilter = value;
        return this;
    }

    /// The name of the table style, such as `TableStyleMedium2`, or null for none.
    ///
    /// #### Returns
    ///
    /// the style name
    public String getStyleName() {
        return styleName;
    }

    /// Sets the table style.
    ///
    /// #### Parameters
    ///
    /// - `value`: the style name, or null for none
    ///
    /// #### Returns
    ///
    /// this table
    public TableDefinition styleName(String value) {
        styleName = value;
        return this;
    }

    /// Whether alternate rows are banded.
    ///
    /// #### Returns
    ///
    /// true for row stripes
    public boolean hasRowStripes() {
        return rowStripes;
    }

    /// Sets whether alternate rows are banded.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for row stripes
    ///
    /// #### Returns
    ///
    /// this table
    public TableDefinition rowStripes(boolean value) {
        rowStripes = value;
        return this;
    }

    /// The column names stored with the table, left to right.
    ///
    /// #### Returns
    ///
    /// a copy of the names
    public List<String> getColumnNames() {
        return new ArrayList<String>(columnNames);
    }

    /// Sets the column names, left to right.
    ///
    /// #### Parameters
    ///
    /// - `names`: the names
    ///
    /// #### Returns
    ///
    /// this table
    public TableDefinition columnNames(List<String> names) {
        columnNames.clear();
        columnNames.addAll(names);
        return this;
    }

    /// The name of one column: the header cell's text, which Excel requires the name to
    /// match; the stored name when the header is blank; or `ColumnN` as Excel names an
    /// unnamed one.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet holding the table, or null
    ///
    /// - `index`: the column, zero for the first of the table
    ///
    /// #### Returns
    ///
    /// the name
    public String columnName(Sheet sheet, int index) {
        if (headerRow && sheet != null) {
            String t = sheet.getCellText(firstRow, firstColumn + index);
            if (t.length() > 0) {
                return t;
            }
        }
        if (index < columnNames.size()) {
            String n = columnNames.get(index);
            if (n != null && n.length() > 0) {
                return n;
            }
        }
        return "Column" + (index + 1);
    }

    // the table after rows or columns are inserted (delta > 0) or removed at `at`; null when
    // the removal took all of it
    TableDefinition shifted(String own, boolean byRows, int at, int delta) {
        int first = byRows ? firstRow : firstColumn;
        int last = byRows ? lastRow : lastColumn;
        int end = at - delta;
        int f;
        int l;
        if (delta > 0) {
            f = first >= at ? first + delta : first;
            l = last >= at ? last + delta : last;
        } else {
            f = first < at ? first : first < end ? at : first + delta;
            l = last < at ? last : last < end ? at - 1 : last + delta;
        }
        // the part pushed past the edge of the sheet goes, and the rest stays a table
        l = Math.min(l, byRows ? Node.MAX_ROW : Node.MAX_COL);
        if (l < f) {
            return null;
        }
        if (f == first && l == last) {
            return formulasMoved(true, own, byRows, at, delta);
        }
        boolean header = headerRow && !(byRows && delta < 0 && first >= at && first < end);
        if (byRows && header && l == f && f < Node.MAX_ROW) {
            // Excel keeps an empty row in a table whose records are all removed
            l = f + 1;
        }
        TableDefinition t = byRows ? new TableDefinition(name, f, firstColumn, l, lastColumn)
                : new TableDefinition(name, firstRow, f, lastRow, l);
        ArrayList<String> named = new ArrayList<String>(columnNames);
        if (!byRows && delta > 0 && at > first) {
            for (int i = 0; i < delta && at - first <= named.size(); i++) {
                named.add(at - first, "");
            }
        } else if (!byRows && delta < 0) {
            for (int c = Math.min(last, end - 1); c >= Math.max(first, at); c--) {
                if (c - first < named.size()) {
                    named.remove(c - first);
                }
            }
        }
        ArrayList<Column> kept = new ArrayList<Column>(columns);
        if (!byRows && delta > 0 && at > first) {
            for (int i = 0; i < delta && at - first <= kept.size(); i++) {
                kept.add(at - first, new Column());
            }
        } else if (!byRows && delta < 0) {
            for (int c = Math.min(last, end - 1); c >= Math.max(first, at); c--) {
                if (c - first < kept.size()) {
                    kept.remove(c - first);
                }
            }
        }
        for (Column c : kept) {
            Column k = new Column();
            k.totalLabel = c.totalLabel;
            k.totalFunction = c.totalFunction;
            k.totalFormula = movedFormula(c.totalFormula, true, own, byRows, at, delta);
            if (k.totalFormula == null && "custom".equals(k.totalFunction)) {
                // which is to say that the formula is the total
                k.totalFunction = null;
            }
            k.formula = movedFormula(c.formula, true, own, byRows, at, delta);
            k.filter = c.filter;
            t.columns.add(k);
        }
        t.totalsRows = byRows && delta < 0 && last >= at && last < end ? 0 : Math.min(totalsRows, l - f);
        return t.headerRow(header).autoFilter(header && autoFilter).styleName(styleName).rowStripes(rowStripes)
                .columnNames(named);
    }

    // the table with the formulas of its columns naming the sheet `old` as `next`
    TableDefinition renamed(Workbook book, String old, String next) {
        ArrayList<Column> named = new ArrayList<Column>(columns.size());
        boolean any = false;
        for (Column c : columns) {
            Column k = new Column();
            k.totalLabel = c.totalLabel;
            k.totalFunction = c.totalFunction;
            k.totalFormula = renamedFormula(book, c.totalFormula, old, next);
            k.formula = renamedFormula(book, c.formula, old, next);
            k.filter = c.filter;
            any |= !same(k.totalFormula, c.totalFormula) || !same(k.formula, c.formula);
            named.add(k);
        }
        return any ? withColumns(named) : this;
    }

    private static String renamedFormula(Workbook book, String formula, String old, String next) {
        if (formula == null) {
            return null;
        }
        ArrayList<String> kept = new ArrayList<String>();
        try {
            Node n = FormulaParser.parse(withoutColumns(formula, kept), false);
            return book.renameRefs(n, old, next, 0) ? withColumns(FormulaParser.print(n, false), kept) : formula;
        } catch (FormulaSyntaxException e) {
            // kept as the file has it
            return formula;
        }
    }

    private TableDefinition withColumns(List<Column> next) {
        TableDefinition t = new TableDefinition(name, firstRow, firstColumn, lastRow, lastColumn);
        t.columns.addAll(next);
        t.totalsRows = totalsRows;
        return t.headerRow(headerRow).autoFilter(autoFilter).styleName(styleName).rowStripes(rowStripes)
                .columnNames(columnNames);
    }

    // the table with the formulas of its columns following rows or columns moved on `edited`,
    // the sheet it is on when `own` is set
    TableDefinition formulasMoved(boolean own, String edited, boolean byRows, int at, int delta) {
        boolean any = false;
        ArrayList<Column> next = new ArrayList<Column>(columns.size());
        for (Column c : columns) {
            String total = movedFormula(c.totalFormula, own, edited, byRows, at, delta);
            String each = movedFormula(c.formula, own, edited, byRows, at, delta);
            if (same(total, c.totalFormula) && same(each, c.formula)) {
                next.add(c);
                continue;
            }
            any = true;
            Column k = new Column();
            k.totalLabel = c.totalLabel;
            k.totalFunction = total == null && "custom".equals(c.totalFunction) ? null : c.totalFunction;
            k.totalFormula = total;
            k.formula = each;
            k.filter = c.filter;
            next.add(k);
        }
        return any ? withColumns(next) : this;
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static final String PLACE = "cn1_columns_";

    // The formula with each reference to columns of a table, `T[Qty]`, which the parser does not
    // read, as a name that stands for it; `kept` gets what each stands for.
    private static String withoutColumns(String f, List<String> kept) {
        if (f.indexOf('[') < 0 || f.indexOf(PLACE) >= 0) {
            return f;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < f.length(); i++) {
            char ch = f.charAt(i);
            if (ch == '"' || ch == '\'') {
                // a text or the quoted name of a sheet
                int end = f.indexOf(ch, i + 1);
                if (end < 0) {
                    return f;
                }
                b.append(f, i, end + 1);
                i = end;
                continue;
            }
            if (ch != '[') {
                b.append(ch);
                continue;
            }
            int end = closing(f, i);
            if (end < 0) {
                return f;
            }
            int from = b.length();
            while (from > 0 && isNamePart(b.charAt(from - 1))) {
                from--;
            }
            String table = b.substring(from);
            b.setLength(from);
            b.append(PLACE).append(kept.size()).append('_');
            kept.add(table + f.substring(i, end + 1));
            i = end;
        }
        return b.toString();
    }

    // where the bracket opened at `at` closes, or -1; an apostrophe makes the next character
    // one of a column's name
    private static int closing(String f, int at) {
        int depth = 0;
        for (int i = at; i < f.length(); i++) {
            char ch = f.charAt(i);
            if (ch == '\'') {
                i++;
            } else if (ch == '[') {
                depth++;
            } else if (ch == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean isNamePart(char ch) {
        return ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '_' || ch == '.'
                || ch == '\\' || ch > 127;
    }

    private static String withColumns(String f, List<String> kept) {
        String out = f;
        for (int i = 0; i < kept.size(); i++) {
            String place = PLACE + i + "_";
            int at = out.indexOf(place);
            if (at >= 0) {
                out = out.substring(0, at) + kept.get(i) + out.substring(at + place.length());
            }
        }
        return out;
    }

    // a column's formula after the move; one that cannot be read goes, as it may name cells that
    // are others now, unless it names columns of a table
    private static String movedFormula(String text, boolean own, String edited, boolean byRows, int at, int delta) {
        if (text == null) {
            return null;
        }
        ArrayList<String> kept = new ArrayList<String>();
        try {
            Node n = FormulaParser.parse(withoutColumns(text, kept), false);
            Node moved = FormulaParser.restructure(n, own, edited, byRows, at, delta);
            return moved == n ? text : withColumns(FormulaParser.print(moved, false), kept); //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
        } catch (FormulaSyntaxException e) {
            return text.indexOf('[') >= 0 ? text : null;
        }
    }
}
