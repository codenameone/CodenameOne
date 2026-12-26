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

import com.codename1.ui.Font;

import java.util.HashMap;
import java.util.Map;

/// Measures text with the platform fonts `DocumentView` draws it in.
///
/// The view's default. A layout measured with one font and drawn with another puts every
/// run where the first font would have ended the previous one, so wider glyphs run into the
/// next word. `PdfMeasurer` measures the PDF's fonts; use it on a view only when its pages
/// must break exactly where the exported PDF's do.
///
/// Widths are measured at [#PIXELS_PER_POINT] pixels per point and scaled back, so they do
/// not depend on the size the view happens to draw at.
public class ScreenMeasurer implements Measurer {
    /// Courier's advance, in ems, for every character.
    static final float MONO_ADVANCE = 0.6f;

    /// The pixel size per point text is measured at.
    static final int PIXELS_PER_POINT = 4;

    private final Map<String, Font> fonts = new HashMap<String, Font>();
    private int fontGeneration = Font.getInstalledFontGeneration();

    /// The platform font a style is drawn in, at a pixel size.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// - `px`: the size in pixels
    ///
    /// #### Returns
    ///
    /// the font
    public Font font(TextStyle style, int px) {
        String key = style.font + (style.bold ? "|b" : "|") + (style.italic ? "i" : "") + px;
        int generation = Font.getInstalledFontGeneration();
        if (generation != fontGeneration) {
            // a font the platform was fetching arrived: the replacements kept here
            // for a family that was missing are no longer the answer
            fontGeneration = generation;
            fonts.clear();
        }
        Font f = fonts.get(key);
        if (f == null) {
            f = create(style, px);
            fonts.put(key, f);
        }
        return f;
    }

    private static Font create(TextStyle style, int px) {
        int s = (style.bold ? Font.STYLE_BOLD : 0) | (style.italic ? Font.STYLE_ITALIC : 0);
        if (isMonospace(style)) {
            // the system monospace font comes in three sizes only: use the nearest, unless
            // even that is far off, where a proportional font of the right size reads better
            Font best = null;
            int[] sizes = {Font.SIZE_SMALL, Font.SIZE_MEDIUM, Font.SIZE_LARGE};
            for (int size : sizes) {
                Font c = Font.createSystemFont(Font.FACE_MONOSPACE, s, size);
                if (best == null || Math.abs(c.getHeight() - px) < Math.abs(best.getHeight() - px)) {
                    best = c;
                }
            }
            if (!Font.isNativeFontSchemeSupported() || Math.abs(best.getHeight() - px) * 4 <= px) {
                return best;
            }
        }
        Font installed = installed(style.font, s, px);
        if (installed != null) {
            return installed;
        }
        if (Font.isNativeFontSchemeSupported()) {
            String name = nativeFallback(style);
            return Font.createTrueTypeFont(name, name).derive(px, s);
        }
        return Font.createSystemFont(Font.FACE_SYSTEM, s, px < 12 ? Font.SIZE_SMALL
                : px > 20 ? Font.SIZE_LARGE : Font.SIZE_MEDIUM);
    }

    /// Generic family names a document uses for "any font of this kind"; these keep the
    /// native fallback instead of whatever the platform happens to alias them to.
    private static final String[] GENERIC = {"Serif", "SansSerif", "Sans-Serif", "Sans",
        "Monospaced", "Monospace", "Dialog", "DialogInput", "System"};

    /// Serif families found on the common hosts: Windows' and Apple's, then Linux's and Android's.
    private static final String[] SERIF_FAMILIES = {"Times New Roman", "Times", "Georgia",
        "Liberation Serif", "DejaVu Serif", "Noto Serif"};

    /// Serif families a document commonly names. Missing, each is drawn in one of
    /// `SERIF_FAMILIES` rather than in the sans-serif native face.
    private static final String[] KNOWN_SERIF = {"Times New Roman", "Times", "Georgia", "Cambria",
        "Garamond", "EB Garamond", "Palatino", "Palatino Linotype", "Book Antiqua", "Baskerville",
        "Baskerville Old Face", "Didot", "Constantia", "Century Schoolbook", "Bookman Old Style",
        "Charter", "Hoefler Text", "Iowan Old Style", "Liberation Serif", "DejaVu Serif", "Noto Serif"};

    /// Office and iWork families commonly missing on a host, each with the nearest family
    /// that usually is installed. Tried only after the document's own family. Calibri is
    /// deliberately absent: it is the default family of every docx and theme, so mapping it
    /// would restyle every document that never named a font, on any host without Office.
    private static final String[][] SUBSTITUTES = {
        {"Segoe UI", "Helvetica Neue"},
        {"Cambria", "Georgia"},
        {"Times New Roman", "Times"},
    };

    /// The native font standing in for a style whose family is not installed, in the weight
    /// the family's name carries. A Keynote theme names faces by PostScript name, as
    /// `HelveticaNeue-Light`; drawn in the regular weight that text came out heavier and,
    /// at 45 points, wide enough that lines Keynote fits on one wrapped onto a second.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// #### Returns
    ///
    /// a `native:` font name
    static String nativeFallback(TextStyle style) {
        String w = style.bold ? "Bold" : weightOf(style.font);
        return (style.italic ? "native:Italic" : "native:Main") + w;
    }

    /// The native weight a family name asks for: `Thin`, `Light`, `Bold`, `Black` or
    /// `Regular`. Read from the words after the family, so "Lightfoot" is not light.
    static String weightOf(String family) {
        if (family == null) {
            return "Regular";
        }
        int cut = Math.max(family.lastIndexOf('-'), family.lastIndexOf(' '));
        if (cut < 0) {
            return "Regular";
        }
        String w = Ids.asciiLower(family.substring(cut + 1));
        if ("thin".equals(w) || "hairline".equals(w) || "ultralight".equals(w) || "extralight".equals(w)
                || "thinitalic".equals(w) || "ultralightitalic".equals(w) || "extralightitalic".equals(w)) {
            return "Thin";
        }
        if ("light".equals(w) || "lightitalic".equals(w) || "book".equals(w)) {
            return "Light";
        }
        if ("bold".equals(w) || "semibold".equals(w) || "demibold".equals(w) || "bolditalic".equals(w)
                || "extrabold".equals(w)) {
            return "Bold";
        }
        if ("black".equals(w) || "heavy".equals(w) || "ultra".equals(w) || "blackitalic".equals(w)) {
            return "Black";
        }
        return "Regular";
    }

    /// The installed font a document's family names, or its substitute, or null.
    private static Font installed(String family, int s, int px) {
        if (family == null || family.length() == 0) {
            return null;
        }
        if ("Serif".equalsIgnoreCase(family)) {
            // a serif face of the platform's, never whatever it aliases "Serif" to; the native
            // fallback is sans-serif, the opposite of what was asked for
            return installedSerif(s, px);
        }
        for (String g : GENERIC) {
            if (g.equalsIgnoreCase(family)) {
                return null;
            }
        }
        Font f = Font.createInstalledFont(family, s, px);
        if (f != null) {
            return f;
        }
        for (String[] sub : SUBSTITUTES) {
            if (sub[0].equalsIgnoreCase(family)) {
                f = Font.createInstalledFont(sub[1], s, px);
                if (f != null) {
                    return f;
                }
            }
        }
        for (String serif : KNOWN_SERIF) {
            if (serif.equalsIgnoreCase(family)) {
                return installedSerif(s, px);
            }
        }
        // a PostScript name (HelveticaNeue-Light) on a host that knows the face by its full
        // name only (Helvetica Neue Light)
        int dash = family.lastIndexOf('-');
        if (dash > 0 && dash < family.length() - 1) {
            String full = spaced(family.substring(0, dash)) + " " + family.substring(dash + 1);
            return Font.createInstalledFont(full, s, px);
        }
        return null;
    }

    // the first of SERIF_FAMILIES the platform has, or null
    private static Font installedSerif(int s, int px) {
        for (String serif : SERIF_FAMILIES) {
            Font f = Font.createInstalledFont(serif, s, px);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    // "HelveticaNeue" to "Helvetica Neue": a space before each capital that follows a
    // lower case letter
    private static String spaced(String camel) {
        StringBuilder b = new StringBuilder(camel.length() + 4);
        for (int i = 0; i < camel.length(); i++) {
            char c = camel.charAt(i);
            if (i > 0 && c >= 'A' && c <= 'Z') {
                char p = camel.charAt(i - 1);
                if (p >= 'a' && p <= 'z') {
                    b.append(' ');
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    private Font measuring(TextStyle style, float points) {
        return font(style, Math.max(1, Math.round(points * PIXELS_PER_POINT)));
    }

    /// True for a style in a monospaced family. Its text is measured on a fixed grid of
    /// Courier's advance, which the PDF export uses too, and drawn a character per cell.
    static boolean isMonospace(TextStyle style) {
        if (style.font == null) {
            return false;
        }
        String f = Ids.asciiLower(style.font);
        return f.indexOf("mono") >= 0 || f.indexOf("courier") >= 0 || f.indexOf("consol") >= 0
                || f.indexOf("menlo") >= 0 || f.indexOf("code") >= 0;
    }

    @Override
    public float width(String text, TextStyle style) {
        if (isMonospace(style)) {
            // no port has a monospaced font at every size, so the grid is Courier's: columns
            // of code line up, and the page breaks exactly where the PDF's do
            return text.length() * MONO_ADVANCE * PdfMeasurer.drawnSize(style);
        }
        return withTrailingSpaces(text, new FontWidths(measuring(style, PdfMeasurer.drawnSize(style))))
                / (float) PIXELS_PER_POINT;
    }

    // a font's string widths, for withTrailingSpaces
    private static final class FontWidths implements DrawingShape.Widths {
        private final Font font;

        FontWidths(Font font) {
            this.font = font;
        }

        @Override
        public float width(String t) {
            return font.stringWidth(t);
        }
    }

    /// The width of a text with its trailing whitespace measured on its own and added. A
    /// layout item is a word with the spaces after it, and the spaces are what keep words
    /// apart; Apple's string sizing hangs a right-to-left string's trailing whitespace outside
    /// its width, so a Hebrew word and its space measured as wide as the word alone and the
    /// native macOS build drew table cells with every word touching. Measuring the run apart
    /// keeps the layout right on a port whose native measure does that, and costs nothing
    /// on the others, where the sum is the same.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    /// - `w`: the platform's measure
    ///
    /// #### Returns
    ///
    /// the width, never less than the text without its trailing whitespace
    static float withTrailingSpaces(String text, DrawingShape.Widths w) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t'
                || text.charAt(end - 1) == '\u00a0')) {
            end--;
        }
        if (end == text.length() || end == 0) {
            return w.width(text);
        }
        return w.width(text.substring(0, end)) + spaceRun(text.substring(end), w);
    }

    // The width of a run of whitespace, measured between two letters. Measured alone it is
    // wrong twice over: Font.stringWidth answers a fixed 5 pixels for a single space whatever
    // the font's size, which at the measuring size made every space a quarter of its width
    // and the words of a Hebrew table cell all but touched; and a whitespace-only string is
    // exactly what a platform may trim. Between letters every port counts it in full.
    static float spaceRun(String run, DrawingShape.Widths w) {
        return Math.max(0, w.width("a" + run + "a") - w.width("aa"));
    }

    @Override
    public float ascent(TextStyle style) {
        Font f = measuring(style, style.size);
        return lineAscent(f.getAscent(), f.getHeight(), style.size * PIXELS_PER_POINT)
                / PIXELS_PER_POINT;
    }

    @Override
    public float descent(TextStyle style) {
        Font f = measuring(style, style.size);
        return (f.getHeight() - f.getAscent()) / (float) PIXELS_PER_POINT;
    }

    /// The ascent a line of a font is laid out with: the reported ascent plus whatever gap
    /// `lineHeight` adds. AppKit puts that gap above the text, not below it: an
    /// `NSLayoutManager` sets Helvetica Light at 100 on a 120 line with its baseline at 97,
    /// where the font reports an ascent of 77. Adding the gap under the descent instead left
    /// the text a sixth of a line high in its box, and the box's first line with it.
    ///
    /// #### Parameters
    ///
    /// - `ascent`: the ascent the font reports, in pixels
    ///
    /// - `height`: the height the font reports, in pixels
    ///
    /// - `size`: the font size, in pixels
    ///
    /// #### Returns
    ///
    /// the ascent in pixels
    static float lineAscent(float ascent, float height, float size) {
        return ascent + lineHeight(height, size) - height;
    }

    /// The height of a line of a font, from the height the platform reports. A font whose
    /// ascent and descent add up to its size and no more, Helvetica and Helvetica Light, has
    /// no line gap in its metrics at all; Keynote, Pages and every AppKit text view set it at
    /// 1.2 times its size (an `NSLayoutManager` answers 120 for Helvetica at 100, where it
    /// answers 122 for Montserrat, whose metrics carry their own gap), and so does this.
    /// Without it two lines of Helvetica Light sat a fifth of a line tighter than in Keynote.
    ///
    /// #### Parameters
    ///
    /// - `height`: the height the font reports, in pixels
    ///
    /// - `size`: the font size, in pixels
    ///
    /// #### Returns
    ///
    /// the line height in pixels
    static float lineHeight(float height, float size) {
        return height <= size * 1.05f ? Math.max(height, size * 1.2f) : height;
    }
}
