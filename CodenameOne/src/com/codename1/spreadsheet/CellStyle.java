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

/// How a cell looks, apart from its number format: the weight and decoration of its text,
/// the colours of its text and background, where its value sits and whether it wraps.
///
/// A style is an immutable value. Each `withX` method answers a copy with one property
/// changed, so styles can be shared between cells and compared with `equals`.
///
/// ```java
/// com.codename1.spreadsheet.Sheet sheet = new Workbook().addSheet("Sheet1");
/// sheet.setCellStyle(0, 0, CellStyle.DEFAULT.withBold(true).withFillColor(0xffff00));
/// ```
public final class CellStyle {
    /// Horizontal alignment by the kind of value: text to the left, numbers to the right.
    public static final int ALIGN_GENERAL = 0;
    /// Horizontal alignment to the left edge.
    public static final int ALIGN_LEFT = 1;
    /// Horizontal alignment in the centre.
    public static final int ALIGN_CENTER = 2;
    /// Horizontal alignment to the right edge.
    public static final int ALIGN_RIGHT = 3;
    /// Vertical alignment to the bottom edge, the default of a spreadsheet.
    public static final int VALIGN_BOTTOM = 0;
    /// Vertical alignment to the top edge.
    public static final int VALIGN_TOP = 1;
    /// Vertical alignment in the middle.
    public static final int VALIGN_MIDDLE = 2;

    /// No colour: the text colour or background the grid would use anyway.
    public static final int NO_COLOR = -1;

    /// A thin line along the top of the cell, for `withBorders`.
    public static final int BORDER_TOP = 1;

    /// A thin line along the right of the cell.
    public static final int BORDER_RIGHT = 2;

    /// A thin line along the bottom of the cell.
    public static final int BORDER_BOTTOM = 4;

    /// A thin line along the left of the cell.
    public static final int BORDER_LEFT = 8;

    /// Thin lines all around the cell.
    public static final int BORDER_ALL = 15;

    /// The rotation of text stacked vertically, one letter under the next, for `withRotation`.
    public static final int ROTATION_STACKED = 255;

    /// The largest font size a style keeps, in points; Excel's own limit.
    public static final int MAX_FONT_SIZE = 409;

    private static final int BOLD = 1;
    private static final int ITALIC = 2;
    private static final int UNDERLINE = 4;
    private static final int STRIKE = 8;
    private static final int WRAP = 16;

    /// The plain style: no decoration, no colours, general alignment, no wrapping.
    public static final CellStyle DEFAULT = new CellStyle(0, NO_COLOR, NO_COLOR, ALIGN_GENERAL, VALIGN_BOTTOM);

    private final int flags;
    private final int textColor;
    private final int fillColor;
    private final int alignment;
    private final int verticalAlignment;
    private final String fontName;
    private final int fontSize;
    private final int borders;
    private final int rotation;

    private CellStyle(int flags, int textColor, int fillColor, int alignment, int verticalAlignment) {
        this(flags, textColor, fillColor, alignment, verticalAlignment, null, 0, 0, 0);
    }

    private CellStyle(int flags, int textColor, int fillColor, int alignment, int verticalAlignment,
            String fontName, int fontSize, int borders, int rotation) {
        this.rotation = rotation == ROTATION_STACKED || rotation >= -90 && rotation <= 90 ? rotation : 0;
        this.fontName = fontName == null || fontName.length() == 0 ? null : fontName;
        this.fontSize = fontSize < 1 || fontSize > MAX_FONT_SIZE ? 0 : fontSize;
        this.borders = borders & BORDER_ALL;
        this.flags = flags;
        this.textColor = textColor < 0 ? NO_COLOR : textColor & 0xffffff;
        this.fillColor = fillColor < 0 ? NO_COLOR : fillColor & 0xffffff;
        this.alignment = alignment < ALIGN_GENERAL || alignment > ALIGN_RIGHT ? ALIGN_GENERAL : alignment;
        this.verticalAlignment = verticalAlignment < VALIGN_BOTTOM || verticalAlignment > VALIGN_MIDDLE
                ? VALIGN_BOTTOM : verticalAlignment;
    }

    /// The source file's own markup for this look, as `{font, fill, border, xf body}`, any of
    /// them null: what a reader saw beyond the model (theme colours, font schemes, protection)
    /// is written back as it was. Never copied by the `with` methods, so an edited look is
    /// written from the model alone; not part of [#equals(Object)].
    String[] xlsxSource;

    /// A copy of this look that carries `source` markup.
    CellStyle sourced(String[] source) {
        CellStyle c = new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName,
                fontSize, borders, rotation);
        c.xlsxSource = source;
        return c;
    }

    private CellStyle flag(int bit, boolean on) {
        int f = on ? flags | bit : flags & ~bit;
        return f == flags ? this : new CellStyle(f, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation);
    }

    /// Whether the text is bold.
    ///
    /// #### Returns
    ///
    /// true for bold text
    public boolean isBold() {
        return (flags & BOLD) != 0;
    }

    /// Whether the text is italic.
    ///
    /// #### Returns
    ///
    /// true for italic text
    public boolean isItalic() {
        return (flags & ITALIC) != 0;
    }

    /// Whether the text is underlined.
    ///
    /// #### Returns
    ///
    /// true for underlined text
    public boolean isUnderline() {
        return (flags & UNDERLINE) != 0;
    }

    /// Whether the text is struck through.
    ///
    /// #### Returns
    ///
    /// true for struck-through text
    public boolean isStrikethrough() {
        return (flags & STRIKE) != 0;
    }

    /// Whether text longer than the cell wraps onto more lines.
    ///
    /// #### Returns
    ///
    /// true when the text wraps
    public boolean isWrap() {
        return (flags & WRAP) != 0;
    }

    /// The colour of the text.
    ///
    /// #### Returns
    ///
    /// an RGB colour such as `0xff0000`, or `NO_COLOR`
    public int getTextColor() {
        return textColor;
    }

    /// The colour of the cell's background.
    ///
    /// #### Returns
    ///
    /// an RGB colour such as `0xffff00`, or `NO_COLOR`
    public int getFillColor() {
        return fillColor;
    }

    /// The horizontal alignment.
    ///
    /// #### Returns
    ///
    /// one of `ALIGN_GENERAL`, `ALIGN_LEFT`, `ALIGN_CENTER` or `ALIGN_RIGHT`
    public int getAlignment() {
        return alignment;
    }

    /// The vertical alignment.
    ///
    /// #### Returns
    ///
    /// one of `VALIGN_BOTTOM`, `VALIGN_TOP` or `VALIGN_MIDDLE`
    public int getVerticalAlignment() {
        return verticalAlignment;
    }

    /// A copy with bold text on or off.
    ///
    /// #### Parameters
    ///
    /// - `bold`: true for bold text
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withBold(boolean bold) {
        return flag(BOLD, bold);
    }

    /// A copy with italic text on or off.
    ///
    /// #### Parameters
    ///
    /// - `italic`: true for italic text
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withItalic(boolean italic) {
        return flag(ITALIC, italic);
    }

    /// A copy with underlined text on or off.
    ///
    /// #### Parameters
    ///
    /// - `underline`: true for underlined text
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withUnderline(boolean underline) {
        return flag(UNDERLINE, underline);
    }

    /// A copy with struck-through text on or off.
    ///
    /// #### Parameters
    ///
    /// - `strikethrough`: true for struck-through text
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withStrikethrough(boolean strikethrough) {
        return flag(STRIKE, strikethrough);
    }

    /// A copy with wrapping on or off.
    ///
    /// #### Parameters
    ///
    /// - `wrap`: true to wrap long text onto more lines
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withWrap(boolean wrap) {
        return flag(WRAP, wrap);
    }

    /// A copy with another text colour.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: an RGB colour such as `0xff0000`, or `NO_COLOR`
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withTextColor(int rgb) {
        return new CellStyle(flags, rgb, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation);
    }

    /// A copy with another background colour.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: an RGB colour such as `0xffff00`, or `NO_COLOR`
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withFillColor(int rgb) {
        return new CellStyle(flags, textColor, rgb, alignment, verticalAlignment, fontName, fontSize, borders, rotation);
    }

    /// A copy with another horizontal alignment.
    ///
    /// #### Parameters
    ///
    /// - `alignment`: one of `ALIGN_GENERAL`, `ALIGN_LEFT`, `ALIGN_CENTER` or `ALIGN_RIGHT`
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withAlignment(int alignment) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation);
    }

    /// A copy with another vertical alignment.
    ///
    /// #### Parameters
    ///
    /// - `verticalAlignment`: one of `VALIGN_BOTTOM`, `VALIGN_TOP` or `VALIGN_MIDDLE`
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withVerticalAlignment(int verticalAlignment) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation);
    }

    /// The name of the font, such as `Arial`, or null for the workbook's default font.
    ///
    /// #### Returns
    ///
    /// the font name or null
    public String getFontName() {
        return fontName;
    }

    /// The size of the text in points, or 0 for the workbook's default size.
    ///
    /// #### Returns
    ///
    /// the size in points or 0
    public int getFontSize() {
        return fontSize;
    }

    /// The sides of the cell that have a thin border, `BORDER_TOP`, `BORDER_RIGHT`,
    /// `BORDER_BOTTOM` and `BORDER_LEFT` or'ed together.
    ///
    /// #### Returns
    ///
    /// the sides, 0 for none
    public int getBorders() {
        return borders;
    }

    /// A copy in another font.
    ///
    /// #### Parameters
    ///
    /// - `name`: the font's name, null for the workbook's default
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withFontName(String name) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, name, fontSize, borders, rotation);
    }

    /// A copy with text of another size.
    ///
    /// #### Parameters
    ///
    /// - `points`: the size in points, 0 for the workbook's default
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withFontSize(int points) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, points, borders, rotation);
    }

    /// A copy with thin borders on the given sides and none on the others.
    ///
    /// #### Parameters
    ///
    /// - `sides`: `BORDER_TOP`, `BORDER_RIGHT`, `BORDER_BOTTOM` and `BORDER_LEFT` or'ed together
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withBorders(int sides) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, sides, rotation);
    }

    /// The angle the text is turned by, in degrees counter-clockwise from -90 to 90, or
    /// `ROTATION_STACKED` for letters stacked one under the next.
    ///
    /// #### Returns
    ///
    /// the angle, 0 for level text
    public int getRotation() {
        return rotation;
    }

    /// A copy with the text turned by another angle.
    ///
    /// #### Parameters
    ///
    /// - `degrees`: from -90 to 90 counter-clockwise, or `ROTATION_STACKED`; anything else is level text
    ///
    /// #### Returns
    ///
    /// the changed style
    public CellStyle withRotation(int degrees) {
        return new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, degrees);
    }

    /// Whether this is the plain style.
    ///
    /// #### Returns
    ///
    /// true when nothing differs from `DEFAULT`
    public boolean isDefault() {
        return equals(DEFAULT);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CellStyle)) {
            return false;
        }
        CellStyle s = (CellStyle) o;
        return s.flags == flags && s.textColor == textColor && s.fillColor == fillColor
                && s.alignment == alignment && s.verticalAlignment == verticalAlignment
                && s.fontSize == fontSize && s.borders == borders && s.rotation == rotation
                && (s.fontName == null ? fontName == null : s.fontName.equals(fontName));
    }

    @Override
    public int hashCode() {
        int h = flags;
        h = h * 31 + textColor;
        h = h * 31 + fillColor;
        h = h * 31 + alignment;
        h = h * 31 + verticalAlignment;
        h = h * 31 + fontSize;
        h = h * 31 + borders;
        h = h * 31 + rotation;
        return h * 31 + (fontName == null ? 0 : fontName.hashCode());
    }

    @Override
    public String toString() {
        return "CellStyle[flags=" + flags + ", text=" + textColor + ", fill=" + fillColor + ", align=" + alignment
                + ", valign=" + verticalAlignment + ", font=" + fontName + ", size=" + fontSize
                + ", borders=" + borders + ", rotation=" + rotation + "]";
    }
}
