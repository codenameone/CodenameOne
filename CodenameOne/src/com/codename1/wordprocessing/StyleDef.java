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

/// A named style definition kept in the document: the character formatting a paragraph in the
/// style takes. A paragraph names its style (`Paragraph.style`); layout looks the definition
/// up by that name and gives its runs whatever they do not set themselves. Word writes it as a
/// custom `w:style`, ODF as a `style:style` in `office:styles`. Built-in styles keep their own
/// look; a document drops definitions that name one.
public final class StyleDef {
    /// Marks a color the style leaves to the run.
    public static final int NO_COLOR = -1;

    /// The style's name, which paragraphs refer to.
    public final String name;

    /// The font family, or null to leave it to the run.
    public final String font;

    /// The size in points, or 0 to leave it to the run.
    public final float size;

    /// The text color as `0xRRGGBB`, or `NO_COLOR`.
    public final int color;

    /// Whether the style makes text bold.
    public final boolean bold;

    /// Whether the style makes text italic.
    public final boolean italic;

    /// Whether the style underlines text.
    public final boolean underline;

    /// True for a character style, applied to runs rather than to whole paragraphs.
    public final boolean character;

    /// Creates a style definition.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name; must not be empty
    ///
    /// - `font`: the font family, or null
    ///
    /// - `size`: the size in points, or 0
    ///
    /// - `color`: the color, or `NO_COLOR`
    ///
    /// - `bold`: bold
    ///
    /// - `italic`: italic
    ///
    /// - `underline`: underline
    public StyleDef(String name, String font, float size, int color, boolean bold, boolean italic,
            boolean underline) {
        if (name == null || name.length() == 0) {
            throw new IllegalArgumentException("A style needs a name");
        }
        this.name = name;
        this.font = font == null || font.length() == 0 ? null : font;
        this.size = Math.max(0, size);
        this.color = color < 0 ? NO_COLOR : color & 0xffffff;
        this.bold = bold;
        this.italic = italic;
        this.underline = underline;
        this.character = false;
    }

    private StyleDef(StyleDef base, boolean character) {
        this.name = base.name;
        this.font = base.font;
        this.size = base.size;
        this.color = base.color;
        this.bold = base.bold;
        this.italic = base.italic;
        this.underline = base.underline;
        this.character = character;
    }

    /// A copy that is, or is not, a character style.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a character style
    ///
    /// #### Returns
    ///
    /// the derived definition
    public StyleDef withCharacter(boolean value) {
        return value == character ? this : new StyleDef(this, value);
    }

    /// Applies this character style to a run: every property the style sets replaces the
    /// run's, and the run remembers the style's name.
    ///
    /// #### Parameters
    ///
    /// - `s`: the run's style
    ///
    /// #### Returns
    ///
    /// the styled run's style
    public TextStyle applyToRun(TextStyle s) {
        TextStyle out = s;
        if (font != null) {
            out = out.withFont(font);
        }
        if (size > 0) {
            out = out.withSize(size);
        }
        if (color != NO_COLOR) {
            out = out.withColor(color);
        }
        if (bold) {
            out = out.withBold(true);
        }
        if (italic) {
            out = out.withItalic(true);
        }
        if (underline) {
            out = out.withUnderline(true);
        }
        return out.withCharStyle(name);
    }

    /// Whether a name is one of the built-in styles (`Normal`, `Heading1` to `Heading6`,
    /// `Title`, `Quote`, `Code`), which keep their own look and take no definition.
    ///
    /// #### Parameters
    ///
    /// - `name`: the style name
    ///
    /// #### Returns
    ///
    /// true for a built-in style
    public static boolean isBuiltIn(String name) {
        return "Normal".equals(name) || "Title".equals(name) || "Quote".equals(name)
                || "Code".equals(name) || name.length() == 8 && name.startsWith("Heading")
                && name.charAt(7) >= '1' && name.charAt(7) <= '6';
    }

    /// The definition that matches a run's formatting: its font, size, color and emphasis.
    ///
    /// #### Parameters
    ///
    /// - `name`: the style's name
    ///
    /// - `s`: the run style to copy
    ///
    /// #### Returns
    ///
    /// the definition
    public static StyleDef of(String name, TextStyle s) {
        return new StyleDef(name, s.font, s.size, s.color, s.bold, s.italic, s.underline);
    }

    /// Applies the style to a run: whatever the run leaves at the default takes the style's
    /// value, and the style's emphasis is added.
    ///
    /// #### Parameters
    ///
    /// - `s`: the run's own style
    ///
    /// #### Returns
    ///
    /// the resolved style
    public TextStyle apply(TextStyle s) {
        TextStyle out = s;
        if (font != null && s.font.equals(TextStyle.DEFAULT.font)) {
            out = out.withFont(font);
        }
        if (size > 0
                && Float.floatToIntBits(s.size) == Float.floatToIntBits(TextStyle.DEFAULT.size)) {
            out = out.withSize(size);
        }
        if (color != NO_COLOR && s.color == TextStyle.DEFAULT.color) {
            out = out.withColor(color);
        }
        if (bold && !out.bold) {
            out = out.withBold(true);
        }
        if (italic && !out.italic) {
            out = out.withItalic(true);
        }
        if (underline && !out.underline) {
            out = out.withUnderline(true);
        }
        return out;
    }

    /// Whether another object is the same definition.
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
        if (!(o instanceof StyleDef)) {
            return false;
        }
        StyleDef d = (StyleDef) o;
        return name.equals(d.name) && (font == null ? d.font == null : font.equals(d.font))
                && Float.floatToIntBits(size) == Float.floatToIntBits(d.size) && color == d.color
                && bold == d.bold && italic == d.italic && underline == d.underline
                && character == d.character;
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return name.hashCode() * 31 + color;
    }
}
