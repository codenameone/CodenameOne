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

/// A set of typographic rules the design wizard (`DocumentDesigner`) applies to a document:
/// a heading and a body font, each with fallbacks, a base size and a modular scale ratio, the
/// line length to aim for and a small palette. A design is data, not a template: the designer
/// derives every size, margin and space from these numbers and the document it is given.
///
/// ```java
/// Document doc = new Document();
/// Document pretty = DocumentDesigner.apply(doc, DesignSystem.MODERN);
/// ```
public final class DesignSystem {
    /// Serif headings and body, generous leading: books and letters.
    public static final DesignSystem CLASSIC = new DesignSystem("Classic",
            new String[] {"Georgia", "Cambria", "Times New Roman"},
            new String[] {"Georgia", "Cambria", "Times New Roman"},
            11.5f, 1.25f, 64, 0.47f, 0x222222, 0x1f2a44, 0x8a6d3b, 0xe9e4d8, 0xf7f5ef, 0x666666,
            true, false);

    /// Sans headings and body on a perfect fourth: clean screen-first documents.
    public static final DesignSystem MODERN = new DesignSystem("Modern",
            new String[] {"Calibri Light", "Arial", "Helvetica"},
            new String[] {"Calibri", "Arial", "Helvetica"},
            11, 1.333f, 66, 0.46f, 0x262626, 0x1b4f8a, 0x1b4f8a, 0xdde7f3, 0xf3f6fa, 0x6b6b6b,
            false, false);

    /// Strong sans headings over a serif body, tight scale: business reports with tables.
    public static final DesignSystem REPORT = new DesignSystem("Report",
            new String[] {"Arial", "Helvetica", "Calibri"},
            new String[] {"Cambria", "Georgia", "Times New Roman"},
            10.5f, 1.2f, 70, 0.47f, 0x1e1e1e, 0x0d3b66, 0xc8553d, 0xd6e0ea, 0xf2f5f8, 0x5f6b76,
            true, false);

    /// Times throughout, small steps between levels: papers and theses.
    public static final DesignSystem ACADEMIC = new DesignSystem("Academic",
            new String[] {"Times New Roman", "Cambria", "Georgia"},
            new String[] {"Times New Roman", "Cambria", "Georgia"},
            12, 1.2f, 68, 0.45f, 0x000000, 0x000000, 0x444444, 0xe6e6e6, 0xf5f5f5, 0x555555,
            true, false);

    /// Large serif display headings on a golden-ish scale over a sans body, justified text.
    public static final DesignSystem EDITORIAL = new DesignSystem("Editorial",
            new String[] {"Garamond", "Georgia", "Times New Roman"},
            new String[] {"Trebuchet MS", "Arial", "Helvetica"},
            10.5f, 1.5f, 58, 0.48f, 0x2b2b2b, 0x111111, 0xb03a2e, 0xeeeeee, 0xf8f8f8, 0x707070,
            false, true);

    private static final DesignSystem[] BUILT_IN = {CLASSIC, MODERN, REPORT, ACADEMIC, EDITORIAL};

    /// The design's display name.
    public final String name;

    private final String[] headingFonts;

    private final String[] bodyFonts;

    /// The body size in points.
    public final float baseSize;

    /// The modular scale ratio between heading levels, above 1.
    public final float ratio;

    /// The line length to aim for, in characters, 45 to 75.
    public final int measure;

    /// The average character width of the body font as a fraction of its size.
    public final float charWidth;

    /// The body text color, 0xRRGGBB.
    public final int textColor;

    /// The heading color.
    public final int headingColor;

    /// The accent color, used for quotes.
    public final int accentColor;

    /// The fill of a table's header row.
    public final int headerFill;

    /// The fill of every other table body row.
    public final int bandFill;

    /// The color of secondary text: captions.
    public final int mutedColor;

    /// True when headings are bold.
    public final boolean boldHeadings;

    /// True when body text is justified.
    public final boolean justify;

    /// A design.
    ///
    /// #### Parameters
    ///
    /// - `name`: the display name
    ///
    /// - `headingFonts`: the heading font, then its fallbacks; copied
    ///
    /// - `bodyFonts`: the body font, then its fallbacks; copied
    ///
    /// - `baseSize`: the body size in points
    ///
    /// - `ratio`: the scale ratio, clamped to 1.05 .. 2
    ///
    /// - `measure`: the target characters per line, clamped to 45 .. 75
    ///
    /// - `charWidth`: the body font's average character width per point of size
    ///
    /// - `textColor`: the body color
    ///
    /// - `headingColor`: the heading color
    ///
    /// - `accentColor`: the quote color
    ///
    /// - `headerFill`: the table header fill
    ///
    /// - `bandFill`: the table band fill
    ///
    /// - `mutedColor`: the caption color
    ///
    /// - `boldHeadings`: bold headings
    ///
    /// - `justify`: justified body text
    public DesignSystem(String name, String[] headingFonts, String[] bodyFonts, float baseSize,
            float ratio, int measure, float charWidth, int textColor, int headingColor,
            int accentColor, int headerFill, int bandFill, int mutedColor, boolean boldHeadings,
            boolean justify) {
        if (name == null || headingFonts == null || headingFonts.length == 0 || bodyFonts == null
                || bodyFonts.length == 0) {
            throw new IllegalArgumentException("A design needs a name and fonts");
        }
        this.name = name;
        this.headingFonts = copy(headingFonts);
        this.bodyFonts = copy(bodyFonts);
        this.baseSize = Math.max(6, Math.min(24, baseSize));
        this.ratio = Math.max(1.05f, Math.min(2, ratio));
        this.measure = Math.max(45, Math.min(75, measure));
        this.charWidth = Math.max(0.3f, Math.min(0.8f, charWidth));
        this.textColor = textColor & 0xffffff;
        this.headingColor = headingColor & 0xffffff;
        this.accentColor = accentColor & 0xffffff;
        this.headerFill = headerFill & 0xffffff;
        this.bandFill = bandFill & 0xffffff;
        this.mutedColor = mutedColor & 0xffffff;
        this.boldHeadings = boldHeadings;
        this.justify = justify;
    }

    private static String[] copy(String[] a) {
        String[] out = new String[a.length];
        System.arraycopy(a, 0, out, 0, a.length);
        return out;
    }

    /// The built-in designs.
    ///
    /// #### Returns
    ///
    /// a fresh array
    public static DesignSystem[] builtIn() {
        DesignSystem[] out = new DesignSystem[BUILT_IN.length];
        System.arraycopy(BUILT_IN, 0, out, 0, out.length);
        return out;
    }

    /// The heading font and its fallbacks, preferred first.
    ///
    /// #### Returns
    ///
    /// a fresh array
    public String[] headingFonts() {
        return copy(headingFonts);
    }

    /// The body font and its fallbacks, preferred first.
    ///
    /// #### Returns
    ///
    /// a fresh array
    public String[] bodyFonts() {
        return copy(bodyFonts);
    }

    /// The heading font: the first of `headingFonts()` that `available` names, or the
    /// preferred one when `available` is null or names none of them.
    ///
    /// #### Parameters
    ///
    /// - `available`: the families the target can render, or null for any
    ///
    /// #### Returns
    ///
    /// the family
    public String headingFont(String[] available) {
        return pick(headingFonts, available);
    }

    /// The body font, chosen as `headingFont` chooses.
    ///
    /// #### Parameters
    ///
    /// - `available`: the families the target can render, or null for any
    ///
    /// #### Returns
    ///
    /// the family
    public String bodyFont(String[] available) {
        return pick(bodyFonts, available);
    }

    private static String pick(String[] stack, String[] available) {
        if (available != null) {
            for (String f : stack) {
                for (String a : available) {
                    if (f.equalsIgnoreCase(a)) {
                        return f;
                    }
                }
            }
        }
        return stack[0];
    }

    /// The size of a heading level on the scale: level 1 is three steps above the body,
    /// level 2 two and level 3 one; levels 4 to 6 are body sized and told apart by weight.
    /// Level 0 is the title, four steps up. Sizes are rounded to half points.
    ///
    /// #### Parameters
    ///
    /// - `level`: 0 for the title, 1 to 6 for a heading
    ///
    /// #### Returns
    ///
    /// the size in points
    public float headingSize(int level) {
        int steps = level <= 0 ? 4 : Math.max(0, 4 - level);
        float s = baseSize;
        for (int i = 0; i < steps; i++) {
            s *= ratio;
        }
        return Math.round(s * 2) / 2f;
    }

    /// The body line spacing multiple: longer lines need more leading so the eye finds the next
    /// one, from 1.25 at 45 characters to 1.45 at 75.
    ///
    /// #### Returns
    ///
    /// the multiple
    public float lineSpacing() {
        return Math.round((1.25f + 0.2f * (measure - 45) / 30f) * 100) / 100f;
    }

    /// The baseline unit every vertical space is a multiple of: half a body line.
    ///
    /// #### Returns
    ///
    /// the unit in points
    public float unit() {
        return Math.round(baseSize * lineSpacing()) / 2f;
    }

    /// The display name.
    ///
    /// #### Returns
    ///
    /// the name
    @Override
    public String toString() {
        return name;
    }
}
