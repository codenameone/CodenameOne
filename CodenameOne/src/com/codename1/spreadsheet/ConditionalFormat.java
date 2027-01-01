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

/// A rule that changes how the cells of a rectangle look while their values meet a
/// condition, as a spreadsheet's conditional formatting does: numbers over a limit in red,
/// the three largest in bold, or a background shaded from one colour to another by value.
///
/// The rule never changes a cell's own style. `Sheet.getEffectiveCellStyle` answers the
/// style with the rule applied, and that is what a grid paints; a file keeps the rule, not
/// the colours it gave. A rule is an immutable value.
///
/// ```java
/// com.codename1.spreadsheet.Sheet sheet = new Workbook().addSheet("Sheet1");
/// sheet.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 1, 1, 20, 1,
///         100, 0, CellStyle.DEFAULT.withTextColor(0xc00000).withBold(true)));
/// ```
public final class ConditionalFormat {
    /// Numbers greater than the first value.
    public static final int GREATER = 0;
    /// Numbers less than the first value.
    public static final int LESS = 1;
    /// Numbers from the first value to the second, both included.
    public static final int BETWEEN = 2;
    /// Numbers equal to the first value.
    public static final int EQUAL = 3;
    /// Text that contains the rule's text, in any case.
    public static final int CONTAINS = 4;
    /// The largest numbers of the rectangle, as many as the first value.
    public static final int TOP = 5;
    /// The smallest numbers of the rectangle, as many as the first value.
    public static final int BOTTOM = 6;
    /// A background shaded from one colour at the smallest number to another at the largest.
    public static final int COLOR_SCALE = 7;

    private final int type;
    private final int firstRow;
    private final int firstColumn;
    private final int lastRow;
    private final int lastColumn;
    private final double value1;
    private final double value2;
    private final String text;
    private final CellStyle format;
    private final int lowColor;
    private final int highColor;

    private ConditionalFormat(int type, int firstRow, int firstColumn, int lastRow, int lastColumn, double value1,
            double value2, String text, CellStyle format, int lowColor, int highColor) {
        if (firstRow < 0 || firstColumn < 0 || lastRow < firstRow || lastColumn < firstColumn) {
            throw new IllegalArgumentException("Not a rectangle of the sheet: rows " + firstRow + " to " + lastRow
                    + ", columns " + firstColumn + " to " + lastColumn);
        }
        this.type = type;
        this.firstRow = firstRow;
        this.firstColumn = firstColumn;
        this.lastRow = lastRow;
        this.lastColumn = lastColumn;
        this.value1 = value1;
        this.value2 = value2;
        this.text = text == null ? "" : text;
        this.format = format == null ? CellStyle.DEFAULT : format;
        this.lowColor = lowColor & 0xffffff;
        this.highColor = highColor & 0xffffff;
    }

    /// A rule that compares each number of a rectangle with a value.
    ///
    /// #### Parameters
    ///
    /// - `type`: `GREATER`, `LESS`, `BETWEEN`, `EQUAL`, `TOP` or `BOTTOM`
    ///
    /// - `firstRow`: the top row
    ///
    /// - `firstColumn`: the left column
    ///
    /// - `lastRow`: the bottom row
    ///
    /// - `lastColumn`: the right column
    ///
    /// - `value`: the value compared with, or the count of `TOP` and `BOTTOM`
    ///
    /// - `upTo`: the upper end of `BETWEEN`, otherwise ignored
    ///
    /// - `format`: the look a matching cell takes: its fill, text colour, bold, italic,
    ///   underline and strikethrough where they differ from the plain style
    ///
    /// #### Returns
    ///
    /// the rule
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for another type or a rectangle outside the sheet
    public static ConditionalFormat compare(int type, int firstRow, int firstColumn, int lastRow, int lastColumn,
            double value, double upTo, CellStyle format) {
        if (type == CONTAINS || type < GREATER || type > BOTTOM) {
            throw new IllegalArgumentException("Not a comparison: " + type);
        }
        return new ConditionalFormat(type, firstRow, firstColumn, lastRow, lastColumn, value, upTo, null, format, 0, 0);
    }

    /// A rule for the cells of a rectangle whose text contains a string, in any case.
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
    /// - `text`: the string looked for
    ///
    /// - `format`: the look a matching cell takes
    ///
    /// #### Returns
    ///
    /// the rule
    public static ConditionalFormat contains(int firstRow, int firstColumn, int lastRow, int lastColumn, String text,
            CellStyle format) {
        return new ConditionalFormat(CONTAINS, firstRow, firstColumn, lastRow, lastColumn, 0, 0, text, format, 0, 0);
    }

    /// A two colour scale: each number's background is shaded between the colour of the
    /// rectangle's smallest number and the colour of its largest.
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
    /// - `low`: the RGB colour of the smallest number
    ///
    /// - `high`: the RGB colour of the largest number
    ///
    /// #### Returns
    ///
    /// the rule
    public static ConditionalFormat colorScale(int firstRow, int firstColumn, int lastRow, int lastColumn, int low,
            int high) {
        return new ConditionalFormat(COLOR_SCALE, firstRow, firstColumn, lastRow, lastColumn, 0, 0, null, null, low,
                high);
    }

    /// The kind of rule.
    ///
    /// #### Returns
    ///
    /// one of the type constants, such as `GREATER` or `COLOR_SCALE`
    public int getType() {
        return type;
    }

    /// The top row of the rectangle.
    ///
    /// #### Returns
    ///
    /// the row
    public int getFirstRow() {
        return firstRow;
    }

    /// The left column of the rectangle.
    ///
    /// #### Returns
    ///
    /// the column
    public int getFirstColumn() {
        return firstColumn;
    }

    /// The bottom row of the rectangle.
    ///
    /// #### Returns
    ///
    /// the row
    public int getLastRow() {
        return lastRow;
    }

    /// The right column of the rectangle.
    ///
    /// #### Returns
    ///
    /// the column
    public int getLastColumn() {
        return lastColumn;
    }

    /// The value compared with, or the count of a `TOP` or `BOTTOM` rule.
    ///
    /// #### Returns
    ///
    /// the value
    public double getValue() {
        return value1;
    }

    /// The upper end of a `BETWEEN` rule.
    ///
    /// #### Returns
    ///
    /// the value
    public double getUpperValue() {
        return value2;
    }

    /// The string a `CONTAINS` rule looks for.
    ///
    /// #### Returns
    ///
    /// the text, empty for other rules
    public String getText() {
        return text;
    }

    /// The look a matching cell takes; the plain style for a colour scale.
    ///
    /// #### Returns
    ///
    /// the format
    public CellStyle getFormat() {
        return format;
    }

    /// The colour of the smallest number of a colour scale.
    ///
    /// #### Returns
    ///
    /// an RGB colour
    public int getLowColor() {
        return lowColor;
    }

    /// The colour of the largest number of a colour scale.
    ///
    /// #### Returns
    ///
    /// an RGB colour
    public int getHighColor() {
        return highColor;
    }

    /// Whether the rectangle covers a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// true inside the rectangle
    public boolean covers(int row, int column) {
        return row >= firstRow && row <= lastRow && column >= firstColumn && column <= lastColumn;
    }

    /// A copy over another rectangle.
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
    /// the moved rule
    public ConditionalFormat withRange(int firstRow, int firstColumn, int lastRow, int lastColumn) {
        return new ConditionalFormat(type, firstRow, firstColumn, lastRow, lastColumn, value1, value2, text, format,
                lowColor, highColor);
    }

    // a copy with another look, for a reader that learns the looks after the rules
    ConditionalFormat withFormat(CellStyle look) {
        return new ConditionalFormat(type, firstRow, firstColumn, lastRow, lastColumn, value1, value2, text, look,
                lowColor, highColor);
    }

    // the rule after rows or columns are inserted (delta > 0) or removed at `at`, or null
    // when every line it covered was removed
    ConditionalFormat shifted(boolean byRows, int at, int delta) {
        int first = byRows ? firstRow : firstColumn;
        int last = byRows ? lastRow : lastColumn;
        int f;
        int l;
        if (delta > 0) {
            f = first >= at ? first + delta : first;
            l = last >= at ? last + delta : last;
        } else {
            int end = at - delta;
            f = first < at ? first : (first < end ? at : first + delta);
            l = last < at ? last : (last < end ? at - 1 : last + delta);
            if (l < f) {
                return null;
            }
        }
        if (f == first && l == last) {
            return this;
        }
        return byRows ? withRange(f, firstColumn, l, lastColumn) : withRange(firstRow, f, lastRow, l);
    }

    // whether the rule reads the numbers of its whole rectangle, not only the cell's
    boolean needsRange() {
        return type == TOP || type == BOTTOM || type == COLOR_SCALE;
    }

    // the look of a cell this rule covers, given its own style and, where the rule needs
    // them, the numbers of the rectangle sorted ascending; null when the rule does not apply
    CellStyle apply(CellStyle base, Object value, String shown, double[] sorted) {
        boolean number = value instanceof Number;
        double v = number ? ((Number) value).doubleValue() : 0;
        boolean hit;
        switch (type) {
            case GREATER:
                hit = number && v > value1;
                break;
            case LESS:
                hit = number && v < value1;
                break;
            case BETWEEN:
                hit = number && v >= Math.min(value1, value2) && v <= Math.max(value1, value2);
                break;
            case EQUAL:
                // adding zero makes minus zero zero, which is equal to it in a cell
                hit = number && Double.compare(v + 0.0, value1 + 0.0) == 0;
                break;
            case CONTAINS:
                hit = shown != null && text.length() > 0 && containsIgnoreCase(shown, text);
                break;
            case TOP:
            case BOTTOM:
                hit = number && ranked(v, sorted);
                break;
            default:
                return number && sorted != null && sorted.length > 0 ? base.withFillColor(shade(v, sorted)) : null;
        }
        return hit ? overlay(base) : null;
    }

    private boolean ranked(double v, double[] sorted) {
        int n = (int) value1;
        if (sorted == null || n <= 0 || sorted.length == 0) {
            return false;
        }
        if (n >= sorted.length) {
            return true;
        }
        return type == TOP ? v >= sorted[sorted.length - n] : v <= sorted[n - 1];
    }

    private int shade(double v, double[] sorted) {
        double lo = sorted[0];
        double hi = sorted[sorted.length - 1];
        // halves, as the distance between two large numbers of either sign is no number
        double span = hi / 2 - lo / 2;
        double t = span > 0 ? (v / 2 - lo / 2) / span : 0;
        t = Math.max(0, Math.min(1, t));
        int r = mix((lowColor >> 16) & 0xff, (highColor >> 16) & 0xff, t);
        int g = mix((lowColor >> 8) & 0xff, (highColor >> 8) & 0xff, t);
        int b = mix(lowColor & 0xff, highColor & 0xff, t);
        return (r << 16) | (g << 8) | b;
    }

    private static int mix(int a, int b, double t) {
        return (int) (a + (b - a) * t + 0.5);
    }

    private static boolean containsIgnoreCase(String s, String part) {
        int max = s.length() - part.length();
        for (int i = 0; i <= max; i++) {
            if (s.regionMatches(true, i, part, 0, part.length())) {
                return true;
            }
        }
        return false;
    }

    private CellStyle overlay(CellStyle base) {
        CellStyle s = base;
        if (format.getFillColor() != CellStyle.NO_COLOR) {
            s = s.withFillColor(format.getFillColor());
        }
        if (format.getTextColor() != CellStyle.NO_COLOR) {
            s = s.withTextColor(format.getTextColor());
        }
        if (format.isBold()) {
            s = s.withBold(true);
        }
        if (format.isItalic()) {
            s = s.withItalic(true);
        }
        if (format.isUnderline()) {
            s = s.withUnderline(true);
        }
        if (format.isStrikethrough()) {
            s = s.withStrikethrough(true);
        }
        return s;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ConditionalFormat)) {
            return false;
        }
        ConditionalFormat c = (ConditionalFormat) o;
        return type == c.type && firstRow == c.firstRow && firstColumn == c.firstColumn && lastRow == c.lastRow
                && lastColumn == c.lastColumn && Double.doubleToLongBits(value1) == Double.doubleToLongBits(c.value1)
                && Double.doubleToLongBits(value2) == Double.doubleToLongBits(c.value2) && text.equals(c.text)
                && format.equals(c.format) && lowColor == c.lowColor && highColor == c.highColor;
    }

    @Override
    public int hashCode() {
        long bits = Double.doubleToLongBits(value1) * 31 + Double.doubleToLongBits(value2);
        int h = type;
        h = h * 31 + firstRow;
        h = h * 31 + firstColumn;
        h = h * 31 + lastRow;
        h = h * 31 + lastColumn;
        h = h * 31 + (int) (bits ^ (bits >>> 32));
        h = h * 31 + text.hashCode();
        h = h * 31 + format.hashCode();
        return h * 31 + lowColor * 7 + highColor;
    }

    @Override
    public String toString() {
        return "ConditionalFormat[type=" + type + ", rows " + firstRow + "-" + lastRow + ", columns " + firstColumn
                + "-" + lastColumn + ", value=" + value1 + ", upTo=" + value2 + ", text=" + text + ", format=" + format
                + "]";
    }
}
