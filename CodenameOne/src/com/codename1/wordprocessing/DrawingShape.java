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

import com.codename1.presentation.ShapeGeometry;

/// What a floating drawing draws: a preset outline from `ShapeGeometry`, its fill and outline,
/// and an optional frame of text. A `Picture` carrying one (see `Picture#shape`) is laid out,
/// wrapped and anchored like any floating picture, and is painted from this description rather
/// than from image bytes.
///
/// Instances are immutable; every `with` method returns a changed copy. Colors are `0xRRGGBB`,
/// and -1 means none.
public final class DrawingShape {
    /// Text at the top of the shape.
    public static final String TOP = "top";

    /// Text in the middle of the shape.
    public static final String MIDDLE = "middle";

    /// Text at the bottom of the shape.
    public static final String BOTTOM = "bottom";

    /// The preset geometry name, one `ShapeGeometry#isKnown` accepts.
    public final String geometry;

    /// The fill color, or -1 for none.
    public final int fill;

    /// The outline color, or -1 for none.
    public final int line;

    /// The outline width in points.
    public final float lineWidth;

    /// The text in the shape, paragraphs separated by newlines; empty for none.
    public final String text;

    /// The text color.
    public final int textColor;

    /// The color of the text outline, or -1 for none.
    public final int textOutline;

    /// The text size in points.
    public final float textSize;

    /// True when the text is bold.
    public final boolean bold;

    /// Where the text sits: `TOP`, `MIDDLE` or `BOTTOM`.
    public final String anchor;

    /// True when the shape casts a drop shadow.
    public final boolean shadow;

    /// True for a text box rather than a shape holding text.
    public final boolean textBox;

    @SuppressWarnings("PMD.ExcessiveParameterList")
    DrawingShape(String geometry, int fill, int line, float lineWidth, String text,
            int textColor, int textOutline, float textSize, boolean bold, String anchor,
            boolean shadow, boolean textBox) {
        this.geometry = geometry != null && ShapeGeometry.isKnown(geometry) ? geometry : "rect";
        this.fill = color(fill);
        this.line = color(line);
        this.lineWidth = Float.isNaN(lineWidth) ? 1 : Math.max(0, Math.min(24, lineWidth));
        this.text = text == null ? "" : text;
        this.textColor = textColor < 0 ? 0 : textColor & 0xffffff;
        this.textOutline = color(textOutline);
        this.textSize = Float.isNaN(textSize) ? 12 : Math.max(4, Math.min(144, textSize));
        this.bold = bold;
        this.anchor = TOP.equals(anchor) || BOTTOM.equals(anchor) ? anchor : MIDDLE;
        this.shadow = shadow;
        this.textBox = textBox;
    }

    private static int color(int c) {
        return c < 0 ? -1 : c & 0xffffff;
    }

    /// A shape drawn the way a new shape looks: a blue fill, a darker outline and white text.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: a preset name; an unknown one draws a rectangle
    ///
    /// #### Returns
    ///
    /// the shape
    public static DrawingShape of(String geometry) {
        boolean line = geometry != null && ShapeGeometry.isLine(geometry);
        return new DrawingShape(geometry, line ? -1 : 0x4472c4, 0x2f528f, line ? 1.5f : 1, "",
                0xffffff, -1, 12, false, MIDDLE, false, false);
    }

    /// A text box: white, a thin black outline and black text at the top.
    ///
    /// #### Parameters
    ///
    /// - `text`: its text
    ///
    /// #### Returns
    ///
    /// the text box
    public static DrawingShape textBox(String text) {
        return new DrawingShape("rect", 0xffffff, 0, 0.75f, text, 0, -1, 12, false, TOP, false,
                true);
    }

    /// A copy with another geometry.
    ///
    /// #### Parameters
    ///
    /// - `value`: the preset name
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withGeometry(String value) {
        return new DrawingShape(value, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox);
    }

    /// A copy with another fill.
    ///
    /// #### Parameters
    ///
    /// - `value`: the color, or -1 for none
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withFill(int value) {
        return new DrawingShape(geometry, value, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox);
    }

    /// A copy with another outline.
    ///
    /// #### Parameters
    ///
    /// - `color`: the color, or -1 for none
    ///
    /// - `width`: the width in points
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withLine(int color, float width) {
        return new DrawingShape(geometry, fill, color, width, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox);
    }

    /// A copy with other text.
    ///
    /// #### Parameters
    ///
    /// - `value`: the text, paragraphs separated by newlines
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withText(String value) {
        return new DrawingShape(geometry, fill, line, lineWidth, value, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox);
    }

    /// A copy whose text looks different.
    ///
    /// #### Parameters
    ///
    /// - `color`: the text color
    ///
    /// - `outline`: the text outline color, or -1 for none
    ///
    /// - `size`: the size in points
    ///
    /// - `isBold`: true for bold text
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withTextLook(int color, int outline, float size, boolean isBold) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, color, outline, size,
                isBold, anchor, shadow, textBox);
    }

    /// A copy with the text placed elsewhere.
    ///
    /// #### Parameters
    ///
    /// - `value`: `TOP`, `MIDDLE` or `BOTTOM`
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withAnchor(String value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, value, shadow, textBox);
    }

    /// A copy with or without a drop shadow.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a shadow
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withShadow(boolean value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, value, textBox);
    }

    /// True when the geometry is an open line, which is stroked and never filled.
    ///
    /// #### Returns
    ///
    /// true for a line
    public boolean isLine() {
        return ShapeGeometry.isLine(geometry);
    }

    /// The color as six hex digits.
    static String hex(int c) {
        return Integer.toHexString(0x1000000 | (c & 0xffffff)).substring(1);
    }

    /// Reads six hex digits, with or without a leading `#`, or answers `fallback`.
    static int parseHex(String s, int fallback) {
        if (s == null) {
            return fallback;
        }
        String t = s.trim();
        if (t.length() > 0 && t.charAt(0) == '#') {
            t = t.substring(1);
        }
        if (t.length() != 6) {
            return fallback;
        }
        try {
            return Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /// The native attribute value: every field, separated by `;`, the text last.
    String nativeValue() {
        return geometry + ";" + fill + ";" + line + ";" + lineWidth + ";" + textColor + ";"
                + textOutline + ";" + textSize + ";" + (bold ? 1 : 0) + ";" + anchor + ";"
                + (shadow ? 1 : 0) + ";" + (textBox ? 1 : 0) + ";" + text;
    }

    /// Reads `nativeValue`, or answers null.
    static DrawingShape fromNative(String v) {
        if (v == null) {
            return null;
        }
        String[] f = new String[12];
        int start = 0;
        for (int i = 0; i < 11; i++) {
            int semi = v.indexOf(';', start);
            if (semi < 0) {
                return null;
            }
            f[i] = v.substring(start, semi);
            start = semi + 1;
        }
        f[11] = v.substring(start);
        try {
            return new DrawingShape(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                    Float.parseFloat(f[3]), f[11], Integer.parseInt(f[4]), Integer.parseInt(f[5]),
                    Float.parseFloat(f[6]), "1".equals(f[7]), f[8], "1".equals(f[9]),
                    "1".equals(f[10]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /// Measures text for `lines`.
    interface Widths {
        /// The width of `s` in the caller's units.
        float width(String s);
    }

    /// The text broken into lines no wider than `max`: at newlines, and between words.
    static java.util.List<String> lines(String text, float max, Widths w) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        int start = 0;
        while (start <= text.length()) {
            int nl = text.indexOf('\n', start);
            String para = nl < 0 ? text.substring(start) : text.substring(start, nl);
            StringBuilder line = new StringBuilder();
            int i = 0;
            while (i < para.length()) {
                int sp = para.indexOf(' ', i);
                String word = sp < 0 ? para.substring(i) : para.substring(i, sp + 1);
                String tried = line.toString() + word;
                if (line.length() > 0 && w.width(tried.trim()) > max) {
                    out.add(line.toString().trim());
                    line.setLength(0);
                }
                line.append(word);
                i = sp < 0 ? para.length() : sp + 1;
            }
            out.add(line.toString().trim());
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return out;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DrawingShape)) {
            return false;
        }
        DrawingShape s = (DrawingShape) o;
        return geometry.equals(s.geometry) && fill == s.fill && line == s.line
                && Float.floatToIntBits(lineWidth) == Float.floatToIntBits(s.lineWidth)
                && text.equals(s.text) && textColor == s.textColor && textOutline == s.textOutline
                && Float.floatToIntBits(textSize) == Float.floatToIntBits(s.textSize)
                && bold == s.bold && anchor.equals(s.anchor) && shadow == s.shadow
                && textBox == s.textBox;
    }

    @Override
    public int hashCode() {
        return ((geometry.hashCode() * 31 + fill) * 31 + line) * 31 + text.hashCode();
    }
}
