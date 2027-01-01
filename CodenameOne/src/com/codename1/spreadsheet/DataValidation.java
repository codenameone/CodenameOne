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

/// A rule for what may be typed into a range of cells: one of a list of choices, a whole or
/// decimal number between two bounds, or text of a length between two bounds. An entry the
/// rule refuses is not written, and the sheet tells its listeners why
/// (see [Sheet#setValidationListener(Sheet.ValidationListener)]).
///
/// A rule is immutable; `Sheet` keeps a list of them, saved in XLSX and ODS files.
public final class DataValidation {
    /// One of a list of choices, from `getSource()`.
    public static final int LIST = 0;
    /// A whole number from `getMinimum()` to `getMaximum()`.
    public static final int WHOLE = 1;
    /// A number from `getMinimum()` to `getMaximum()`.
    public static final int DECIMAL = 2;
    /// Text whose length is from `getMinimum()` to `getMaximum()`.
    public static final int TEXT_LENGTH = 3;

    private final int type;
    private final int firstRow;
    private final int firstColumn;
    private final int lastRow;
    private final int lastColumn;
    private final String source;
    private final double minimum;
    private final double maximum;
    private final String message;

    private DataValidation(int type, int firstRow, int firstColumn, int lastRow, int lastColumn, String source,
            double minimum, double maximum, String message) {
        if (type < LIST || type > TEXT_LENGTH) {
            throw new IllegalArgumentException("Not a validation type: " + type);
        }
        if (firstRow < 0 || firstColumn < 0 || lastRow < firstRow || lastColumn < firstColumn) {
            throw new IllegalArgumentException("Not a range of cells");
        }
        this.type = type;
        this.firstRow = firstRow;
        this.firstColumn = firstColumn;
        this.lastRow = lastRow;
        this.lastColumn = lastColumn;
        this.source = source == null ? "" : source;
        this.minimum = Math.min(minimum, maximum);
        this.maximum = Math.max(minimum, maximum);
        this.message = message;
    }

    /// A rule that accepts one of a list of choices.
    ///
    /// #### Parameters
    ///
    /// - `firstRow`: the range's first row
    /// - `firstColumn`: the range's first column
    /// - `lastRow`: the range's last row
    /// - `lastColumn`: the range's last column
    /// - `source`: the choices separated by commas, such as `Yes,No,Maybe`, or a range of
    ///   this sheet holding them, such as `$F$1:$F$4`
    ///
    /// #### Returns
    ///
    /// the rule
    public static DataValidation list(int firstRow, int firstColumn, int lastRow, int lastColumn, String source) {
        return new DataValidation(LIST, firstRow, firstColumn, lastRow, lastColumn, source, 0, 0, null);
    }

    /// A rule that accepts a number, or text of a length, between two bounds.
    ///
    /// #### Parameters
    ///
    /// - `type`: `WHOLE`, `DECIMAL` or `TEXT_LENGTH`
    /// - `firstRow`: the range's first row
    /// - `firstColumn`: the range's first column
    /// - `lastRow`: the range's last row
    /// - `lastColumn`: the range's last column
    /// - `minimum`: the least accepted
    /// - `maximum`: the most accepted
    ///
    /// #### Returns
    ///
    /// the rule
    public static DataValidation between(int type, int firstRow, int firstColumn, int lastRow, int lastColumn,
            double minimum, double maximum) {
        if (type == LIST) {
            throw new IllegalArgumentException("A list rule takes its choices, not bounds");
        }
        return new DataValidation(type, firstRow, firstColumn, lastRow, lastColumn, null, minimum, maximum, null);
    }

    /// This rule with the message shown when it refuses an entry.
    ///
    /// #### Parameters
    ///
    /// - `value`: the message, or null for one made from the rule
    ///
    /// #### Returns
    ///
    /// the rule
    public DataValidation withMessage(String value) {
        return new DataValidation(type, firstRow, firstColumn, lastRow, lastColumn, source, minimum, maximum,
                value == null || value.length() == 0 ? null : value);
    }

    /// The kind of rule.
    ///
    /// #### Returns
    ///
    /// `LIST`, `WHOLE`, `DECIMAL` or `TEXT_LENGTH`
    public int getType() {
        return type;
    }

    /// The range's first row.
    ///
    /// #### Returns
    ///
    /// the row
    public int getFirstRow() {
        return firstRow;
    }

    /// The range's first column.
    ///
    /// #### Returns
    ///
    /// the column
    public int getFirstColumn() {
        return firstColumn;
    }

    /// The range's last row.
    ///
    /// #### Returns
    ///
    /// the row
    public int getLastRow() {
        return lastRow;
    }

    /// The range's last column.
    ///
    /// #### Returns
    ///
    /// the column
    public int getLastColumn() {
        return lastColumn;
    }

    /// A list rule's choices as written: comma separated, or where they are read from, which is a
    /// range such as `E1:E9` or, after an equals sign, any formula that gives cells or values:
    /// `=Prices!$A$1:$A$9`, `=Colors` for a defined name.
    ///
    /// #### Returns
    ///
    /// the source, empty for other rules
    public String getSource() {
        return source;
    }

    /// The least a bounded rule accepts.
    ///
    /// #### Returns
    ///
    /// the bound
    public double getMinimum() {
        return minimum;
    }

    /// The most a bounded rule accepts.
    ///
    /// #### Returns
    ///
    /// the bound
    public double getMaximum() {
        return maximum;
    }

    /// The message given when the rule refuses an entry, null when it makes its own.
    ///
    /// #### Returns
    ///
    /// the message
    public String getMessage() {
        return message;
    }

    /// True when the rule covers a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the cell's row
    /// - `column`: the cell's column
    ///
    /// #### Returns
    ///
    /// true when inside the range
    public boolean covers(int row, int column) {
        return row >= firstRow && row <= lastRow && column >= firstColumn && column <= lastColumn;
    }

    /// True when the source is a range of cells or a formula rather than a list of choices.
    ///
    /// #### Returns
    ///
    /// true for a range
    public boolean isRangeSource() {
        return type == LIST && !source.startsWith("\"")
                && (source.startsWith("=") || source.indexOf(',') < 0 && source.indexOf(':') > 0);
    }

    /// The choices of a list whose source lists them, trimmed.
    ///
    /// #### Returns
    ///
    /// the choices, empty for a range source or another rule
    public List<String> getInlineChoices() {
        ArrayList<String> out = new ArrayList<String>();
        if (type != LIST || isRangeSource()) {
            return out;
        }
        String s = source;
        if (s.length() > 1 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
            s = s.substring(1, s.length() - 1);
        }
        int start = 0;
        while (start <= s.length()) {
            int comma = s.indexOf(',', start);
            int end = comma < 0 ? s.length() : comma;
            String item = s.substring(start, end).trim();
            if (item.length() > 0) {
                out.add(item);
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return out;
    }

    // why a typed entry is refused by a bounded rule, null when accepted; list rules are
    // checked by the sheet, which can read a range source
    String refuseBounded(String typed) {
        if (type == TEXT_LENGTH) {
            // the mark that makes an entry text is not part of what is kept
            int n = typed.startsWith("'") ? typed.length() - 1 : typed.length();
            return n >= minimum && n <= maximum ? null
                    : refusal("Enter text from " + fmt(minimum) + " to " + fmt(maximum) + " characters long");
        }
        // as the cell itself reads what is typed
        Double read = Values.parseNumber(typed);
        if (read == null) {
            return refusal(type == WHOLE ? "Enter a whole number" : "Enter a number");
        }
        double v = read.doubleValue();
        if (type == WHOLE && v != Math.floor(v)) {
            return refusal("Enter a whole number");
        }
        return v >= minimum && v <= maximum ? null
                : refusal("Enter a number from " + fmt(minimum) + " to " + fmt(maximum));
    }

    String refusal(String made) {
        return message != null ? message : made;
    }

    static String fmt(double d) {
        return d == Math.floor(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }

    // the rule moved for rows or columns inserted (delta > 0) or removed at `at`; null when
    // the removal took its whole range or the insertion pushed it off the sheet
    DataValidation shifted(boolean byRows, int at, int delta) {
        String from = source;
        int a = byRows ? firstRow : firstColumn;
        int b = byRows ? lastRow : lastColumn;
        if (delta > 0) {
            if (a >= at) {
                a += delta;
            }
            if (b >= at) {
                b += delta;
            }
            int max = byRows ? Node.MAX_ROW : Node.MAX_COL;
            if (a > max) {
                return null;
            }
            b = Math.min(b, max);
        } else {
            int gone = -delta;
            int na = a >= at + gone ? a - gone : Math.min(a, at);
            int nb = b >= at + gone ? b - gone : b >= at ? at - 1 : b;
            if (nb < na) {
                return null;
            }
            // the source is written for the first cell: for the first one left, when that goes
            int lost = a >= at ? Math.min(at + gone - a, gone) : 0;
            if (lost > 0) {
                from = sourceMoved(byRows ? lost : 0, byRows ? 0 : lost);
            }
            a = na;
            b = nb;
        }
        return byRows ? new DataValidation(type, a, firstColumn, b, lastColumn, from, minimum, maximum, message)
                : new DataValidation(type, firstRow, a, lastRow, b, from, minimum, maximum, message);
    }

    // A list rule of these choices exactly. One with a comma in it, or spaces around it, cannot be
    // written in a comma separated list: the choices are then an array constant.
    static DataValidation ofChoices(List<String> items) {
        StringBuilder plain = new StringBuilder();
        StringBuilder array = new StringBuilder("={");
        boolean exact = true;
        for (String item : items) {
            exact &= item.indexOf(',') < 0 && item.trim().length() == item.length();
            plain.append(plain.length() == 0 ? "" : ",").append(item);
            array.append(array.length() == 2 ? "" : ",").append('"').append(item.replace("\"", "\"\"")).append('"');
        }
        if (!exact) {
            return list(0, 0, 0, 0, array.append('}').toString());
        }
        DataValidation d = list(0, 0, 0, 0, plain.toString());
        // quoted where the text by itself would name cells: the one choice A1:A2
        return d.isRangeSource() || plain.length() > 0 && plain.charAt(0) == '"'
                ? list(0, 0, 0, 0, "\"" + plain + "\"") : d;
    }

    // the choices of a list written out, as `ofChoices` has them; null for one read from cells or
    // made by any other formula
    List<String> writtenChoices() {
        if (type == LIST && !isRangeSource()) {
            return getInlineChoices();
        }
        Node n = sourceNode();
        if (n == null || n.kind != Node.ARRAY) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - no list is not an empty one
        }
        ArrayList<String> out = new ArrayList<String>();
        for (Object[] line : n.array) {
            for (Object o : line) {
                if (!(o instanceof String)) {
                    return null; //NOPMD ReturnEmptyCollectionRatherThanNull - as above
                }
                out.add((String) o);
            }
        }
        return out;
    }

    // the formula a list is read from, null for one written out and for text that is no formula
    Node sourceNode() {
        if (!isRangeSource()) {
            return null;
        }
        try {
            return FormulaParser.parse(source.startsWith("=") ? source.substring(1) : source, false);
        } catch (FormulaSyntaxException e) {
            return null;
        }
    }

    // the source after rows or columns moved on the sheet `edited`, which is the rule's own
    // when `own` is set
    String shiftedSource(boolean own, String edited, boolean byRows, int at, int delta) {
        Node n = sourceNode();
        if (n == null) {
            return source;
        }
        Node moved = FormulaParser.restructure(n, own, edited, byRows, at, delta);
        return moved == n ? source : "=" + FormulaParser.print(moved, false); //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
    }

    // whether the source has a relative reference, and so reads other cells for other cells
    boolean sourceMoves() {
        Node n = sourceNode();
        return n != null && !FormulaParser.print(n, false).equals(FormulaParser.print(FormulaParser.shift(n, 1, 1), false));
    }

    // the source with its relative references moved, as a pasted formula's are
    String sourceMoved(int rows, int columns) {
        Node n = rows == 0 && columns == 0 ? null : sourceNode();
        return n == null ? source : "=" + FormulaParser.print(FormulaParser.shift(n, rows, columns), false);
    }

    DataValidation withRange(DataValidation o) {
        return new DataValidation(type, o.firstRow, o.firstColumn, o.lastRow, o.lastColumn, source, minimum, maximum, message);
    }

    DataValidation withSource(String next) {
        return next.equals(source) ? this
                : new DataValidation(type, firstRow, firstColumn, lastRow, lastColumn, next, minimum, maximum, message);
    }

    // the same rule over another range
    DataValidation moved(int r1, int c1, int r2, int c2) {
        return new DataValidation(type, r1, c1, r2, c2, source, minimum, maximum, message);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DataValidation)) {
            return false;
        }
        DataValidation d = (DataValidation) o;
        return type == d.type && firstRow == d.firstRow && firstColumn == d.firstColumn && lastRow == d.lastRow
                && lastColumn == d.lastColumn && source.equals(d.source)
                && Double.doubleToLongBits(minimum) == Double.doubleToLongBits(d.minimum)
                && Double.doubleToLongBits(maximum) == Double.doubleToLongBits(d.maximum)
                && (message == null ? d.message == null : message.equals(d.message));
    }

    @Override
    public int hashCode() {
        return (((type * 31 + firstRow) * 31 + firstColumn) * 31 + lastRow) * 31 + lastColumn + source.hashCode();
    }
}
