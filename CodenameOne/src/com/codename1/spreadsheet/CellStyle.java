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
    // cell protection, applied only while the sheet is protected; a cell is locked and its
    // formula shown unless a bit says otherwise, so the default look has neither bit
    private static final int UNLOCKED = 32;
    private static final int FORMULA_HIDDEN = 64;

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
    // a theme colour reference, -1 for none, with the tint as written (null for none); the
    // matching rgb field holds its colour resolved through the workbook theme
    private int textTheme = -1;
    private String textTint;
    private int fillTheme = -1;
    private String fillTint;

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

    /// The source file's own markup for this look, as `{font, fill, border, xf body, named
    /// style, alternate start tags, Choice attributes, Choice children}`, any of
    /// them null: what a reader saw beyond the model (theme colours, font schemes, protection)
    /// is written back as it was. Never copied by the `with` methods, so an edited look is
    /// written from the model alone; not part of [#equals(Object)].
    String[] xlsxSource;
    private String sourceKey;

    /// The look with what the source says beyond it. Two looks may be equal here and not be one in
    /// the file, a red border and a blue one for instance, and a save has to keep them apart.
    String sourceKey() {
        if (sourceKey == null) {
            StringBuilder b = new StringBuilder(toString());
            for (int i = 0; xlsxSource != null && i < xlsxSource.length; i++) {
                b.append('\n').append(i).append(xlsxSource[i] == null ? "" : xlsxSource[i]);
            }
            sourceKey = b.toString();
        }
        return sourceKey;
    }

    /// A copy of this look that carries `source` markup.
    CellStyle sourced(String[] source) {
        CellStyle c = new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName,
                fontSize, borders, rotation);
        c.xlsxSource = source;
        return carry(c, false, false);
    }

    /// `c` with this look's theme colour references, less the ones a new rgb colour replaced.
    private CellStyle carry(CellStyle c, boolean clearText, boolean clearFill) {
        if (!clearText) {
            c.textTheme = textTheme;
            c.textTint = textTint;
        }
        if (!clearFill) {
            c.fillTheme = fillTheme;
            c.fillTint = fillTint;
        }
        return c;
    }

    /// A copy whose text colour is theme colour `index` with `tint` (as written, null for
    /// none), shown as `rgb` until the workbook theme resolves it.
    CellStyle withTextTheme(int index, String tint, int rgb) {
        // withTextColor always answers a new look
        CellStyle c = withTextColor(rgb);
        c.textTheme = index < 0 ? -1 : index;
        c.textTint = index < 0 ? null : tint;
        return c;
    }

    /// A copy whose fill is theme colour `index` with `tint`, shown as `rgb`.
    CellStyle withFillTheme(int index, String tint, int rgb) {
        // withFillColor always answers a new look
        CellStyle c = withFillColor(rgb);
        c.fillTheme = index < 0 ? -1 : index;
        c.fillTint = index < 0 ? null : tint;
        return c;
    }

    /// A copy showing `text` and `fill` for its theme colours, references and source kept.
    CellStyle resolvedTheme(int text, int fill) {
        CellStyle c = new CellStyle(flags, textTheme >= 0 ? text : textColor, fillTheme >= 0 ? fill : fillColor,
                alignment, verticalAlignment, fontName, fontSize, borders, rotation);
        c.xlsxSource = xlsxSource;
        return carry(c, false, false);
    }

    /// `rgb` with an Office tint: a negative tint darkens the luminance by that fraction, a
    /// positive one lightens it by that fraction of what is left to white.
    static int tint(int rgb, double tint) {
        if (tint == 0) {
            return rgb;
        }
        double r = ((rgb >> 16) & 0xff) / 255.0;
        double g = ((rgb >> 8) & 0xff) / 255.0;
        double b = (rgb & 0xff) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double l = (max + min) / 2;
        double h = 0;
        double sat = 0;
        if (max != min) {
            double d = max - min;
            sat = l > 0.5 ? d / (2 - max - min) : d / (max + min);
            if (max == r) {
                h = (g - b) / d + (g < b ? 6 : 0);
            } else if (max == g) {
                h = (b - r) / d + 2;
            } else {
                h = (r - g) / d + 4;
            }
            h /= 6;
        }
        l = tint < 0 ? l * (1 + tint) : l * (1 - tint) + tint;
        l = Math.max(0, Math.min(1, l));
        if (sat == 0) {
            int v = (int) (l * 255 + 0.5);
            return (v << 16) | (v << 8) | v;
        }
        double q = l < 0.5 ? l * (1 + sat) : l + sat - l * sat;
        double p = 2 * l - q;
        return (channel(p, q, h + 1.0 / 3) << 16) | (channel(p, q, h) << 8) | channel(p, q, h - 1.0 / 3);
    }

    private static int channel(double p, double q, double t) {
        double u = t < 0 ? t + 1 : t > 1 ? t - 1 : t;
        double v;
        if (u < 1.0 / 6) {
            v = p + (q - p) * 6 * u;
        } else if (u < 0.5) {
            v = q;
        } else if (u < 2.0 / 3) {
            v = p + (q - p) * (2.0 / 3 - u) * 6;
        } else {
            v = p;
        }
        return Math.max(0, Math.min(255, (int) (v * 255 + 0.5)));
    }

    /// The theme colour index of the text, `-1` when the text colour is an rgb value or none.
    public int getTextThemeColor() {
        return textTheme;
    }

    /// The tint of the theme text colour as written in the source, null for none.
    public String getTextThemeTint() {
        return textTint;
    }

    /// The theme colour index of the fill, `-1` when the fill is an rgb value or none.
    public int getFillThemeColor() {
        return fillTheme;
    }

    /// The tint of the theme fill as written in the source, null for none.
    public String getFillThemeTint() {
        return fillTint;
    }

    private CellStyle flag(int bit, boolean on) {
        int f = on ? flags | bit : flags & ~bit;
        return f == flags ? this : carry(new CellStyle(f, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation), false, false);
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

    /// Whether the cell is locked: while its sheet is protected, a locked cell cannot be
    /// edited. Cells are locked unless a look says otherwise.
    ///
    /// #### Returns
    ///
    /// true when the cell is locked
    public boolean isLocked() {
        return (flags & UNLOCKED) == 0;
    }

    /// A copy whose cells are locked or unlocked while their sheet is protected.
    ///
    /// #### Parameters
    ///
    /// - `locked`: false to let the cell be edited on a protected sheet
    ///
    /// #### Returns
    ///
    /// the new look
    public CellStyle withLocked(boolean locked) {
        return flag(UNLOCKED, !locked);
    }

    /// Whether the cell's formula is hidden while its sheet is protected: the cell shows its
    /// value and the formula bar shows nothing.
    ///
    /// #### Returns
    ///
    /// true when the formula is hidden
    public boolean isFormulaHidden() {
        return (flags & FORMULA_HIDDEN) != 0;
    }

    /// A copy whose formula is hidden, or shown, while its sheet is protected.
    ///
    /// #### Parameters
    ///
    /// - `hidden`: true to hide the formula
    ///
    /// #### Returns
    ///
    /// the new look
    public CellStyle withFormulaHidden(boolean hidden) {
        return flag(FORMULA_HIDDEN, hidden);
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
        return carry(new CellStyle(flags, rgb, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation), true, false);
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
        return carry(new CellStyle(flags, textColor, rgb, alignment, verticalAlignment, fontName, fontSize, borders, rotation), false, true);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation), false, false);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, rotation), false, false);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, name, fontSize, borders, rotation), false, false);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, points, borders, rotation), false, false);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, sides, rotation), false, false);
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
        return carry(new CellStyle(flags, textColor, fillColor, alignment, verticalAlignment, fontName, fontSize, borders, degrees), false, false);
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
                && (s.fontName == null ? fontName == null : s.fontName.equals(fontName))
                && s.textTheme == textTheme && s.fillTheme == fillTheme
                && (s.textTint == null ? textTint == null : s.textTint.equals(textTint))
                && (s.fillTint == null ? fillTint == null : s.fillTint.equals(fillTint));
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
        h = h * 31 + textTheme;
        h = h * 31 + fillTheme;
        h = h * 31 + (textTint == null ? 0 : textTint.hashCode());
        h = h * 31 + (fillTint == null ? 0 : fillTint.hashCode());
        return h * 31 + (fontName == null ? 0 : fontName.hashCode());
    }

    @Override
    public String toString() {
        return "CellStyle[flags=" + flags + ", text=" + textColor + ", fill=" + fillColor + ", align=" + alignment
                + ", valign=" + verticalAlignment + ", font=" + fontName + ", size=" + fontSize
                + ", borders=" + borders + ", rotation=" + rotation
                + ", textTheme=" + textTheme + "/" + textTint + ", fillTheme=" + fillTheme + "/" + fillTint + "]";
    }
}
