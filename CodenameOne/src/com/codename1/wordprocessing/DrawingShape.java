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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

    /// The editable source a composite drawing paints from -- SmartArt, a chart or ink -- or
    /// null for a plain shape.
    public final DrawingGraphic graphic;

    /// The clockwise rotation about the drawing's center, in degrees, 0 to 359.
    public final int rotation;

    /// True when the text runs top to bottom, turned a quarter clockwise.
    public final boolean verticalText;

    /// True when vertical text runs bottom to top instead, turned a quarter counterclockwise.
    /// Meaningless unless `verticalText` is set.
    public final boolean upwardText;

    /// No text warp.
    public static final String NO_WARP = "none";
    /// Text bowed upward along an arch.
    public static final String ARCH_UP = "archUp";
    /// Text bowed downward.
    public static final String ARCH_DOWN = "archDown";
    /// Text along a wave.
    public static final String WAVE = "wave";
    /// Text slanting up from left to right.
    public static final String SLANT_UP = "slantUp";

    /// The WordArt transform bending the text: `NO_WARP`, `ARCH_UP`, `ARCH_DOWN`, `WAVE` or
    /// `SLANT_UP`. Each glyph is moved up or down by `warpOffset` for where it sits on its line.
    public final String warp;

    /// The reading direction of the text's paragraphs: `Paragraph.DIRECTION_RTL`,
    /// `Paragraph.DIRECTION_LTR`, or `Paragraph.DIRECTION_INHERIT`, where each line reads in
    /// the direction of its first strong character. A Word document keeps it as `w:bidi` on
    /// the paragraphs of the text box.
    public final int textDirection;

    // set once by the copy that creates the shape, never changed after it is handed out
    private List<Block> content;
    private String chainId;
    private int chainSeq;

    @SuppressWarnings("PMD.ExcessiveParameterList")
    DrawingShape(String geometry, int fill, int line, float lineWidth, String text,
            int textColor, int textOutline, float textSize, boolean bold, String anchor,
            boolean shadow, boolean textBox) {
        this(geometry, fill, line, lineWidth, text, textColor, textOutline, textSize, bold, anchor,
                shadow, textBox, null, 0, false, NO_WARP, false, Paragraph.DIRECTION_INHERIT);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private DrawingShape(String geometry, int fill, int line, float lineWidth, String text,
            int textColor, int textOutline, float textSize, boolean bold, String anchor,
            boolean shadow, boolean textBox, DrawingGraphic graphic, int rotation,
            boolean verticalText, String warp, boolean upwardText, int textDirection) {
        this.textDirection = textDirection == Paragraph.DIRECTION_LTR || textDirection == Paragraph.DIRECTION_RTL
                ? textDirection : Paragraph.DIRECTION_INHERIT;
        this.graphic = graphic;
        this.upwardText = verticalText && upwardText;
        this.warp = isWarp(warp) ? warp : NO_WARP;
        this.rotation = (rotation % 360 + 360) % 360;
        this.verticalText = verticalText;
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
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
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
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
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
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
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
        DrawingShape out = new DrawingShape(geometry, fill, line, lineWidth, value, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection);
        out.chainId = chainId;
        out.chainSeq = chainSeq;
        out.content = content == null ? null : out.text.equals(text) ? content : retext(content, out.text);
        return out;
    }

    // the paragraphs of `blocks` carrying `value`, one per line: a paragraph whose text did
    // not change is kept whole, a changed one keeps its formatting and the style its text
    // started with, and a new line gets a plain paragraph
    private static List<Block> retext(List<Block> blocks, String value) {
        List<Block> out = new ArrayList<Block>();
        List<Paragraph> paras = new ArrayList<Paragraph>();
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                paras.add((Paragraph) b);
            }
        }
        int start = 0;
        int k = 0;
        while (start <= value.length()) {
            int end = value.indexOf('\n', start);
            if (end < 0) {
                end = value.length();
            }
            String line = value.substring(start, end);
            Paragraph p = k < paras.size() ? paras.get(k) : null;
            if (p == null) {
                Paragraph last = paras.isEmpty() ? null : paras.get(paras.size() - 1);
                p = last == null ? new Paragraph(null, RichText.of(line))
                        : last.withText(RichText.of(line, styleOf(last)));
            } else if (!line.equals(p.text.displayText())) {
                p = p.withText(RichText.of(line, styleOf(p)));
            }
            out.add(p);
            k++;
            start = end + 1;
        }
        return Collections.unmodifiableList(out);
    }

    private static TextStyle styleOf(Paragraph p) {
        return p.text.length() > 0 ? p.text.styleAt(0) : TextStyle.DEFAULT;
    }

    /// The text as formatted blocks: paragraphs with their runs, lists and tables, the way a
    /// word processor keeps the inside of a text box. Null when the shape's text is plain,
    /// one paragraph per line of `text`, which then stays the whole story.
    ///
    /// #### Returns
    ///
    /// the blocks, read only, or null
    public List<Block> content() {
        return content;
    }

    /// A copy whose text is these blocks; `text` becomes their plain text, paragraphs and
    /// table rows on lines of their own.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the blocks, or null for plain text
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withContent(List<Block> blocks) {
        StringBuilder b = new StringBuilder();
        if (blocks != null) {
            for (int i = 0; i < blocks.size(); i++) {
                if (i > 0) {
                    b.append('\n');
                }
                Document.appendPlainText(b, blocks.get(i));
            }
        }
        DrawingShape out = blocks == null ? withText(text) : withText(b.toString());
        out.content = blocks == null ? null
                : Collections.unmodifiableList(new ArrayList<Block>(blocks));
        return out;
    }

    /// The chain of linked text boxes this one belongs to: text that overflows one box
    /// continues in the next box of the same chain. Null for a box of its own.
    ///
    /// #### Returns
    ///
    /// the chain's name, or null
    public String chain() {
        return chainId;
    }

    /// The box's place in its chain, 0 for the first, which holds the chain's whole text.
    ///
    /// #### Returns
    ///
    /// the place
    public int chainSequence() {
        return chainSeq;
    }

    /// A copy linked into a chain of text boxes.
    ///
    /// #### Parameters
    ///
    /// - `name`: the chain's name, or null to unlink
    /// - `sequence`: the box's place in it, 0 for the first
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withChain(String name, int sequence) {
        DrawingShape out = withText(text);
        out.chainId = name;
        out.chainSeq = name == null ? 0 : Math.max(0, sequence);
        return out;
    }

    // carries the formatted text and the chain of `from` onto a copy that kept its text
    private DrawingShape flowOf(DrawingShape from) {
        if (text.equals(from.text)) {
            content = from.content;
        }
        chainId = from.chainId;
        chainSeq = from.chainSeq;
        return this;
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
                isBold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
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
                textSize, bold, value, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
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
                textSize, bold, anchor, value, textBox, graphic, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
    }

    /// A drawing painted from a SmartArt diagram, a chart or ink, with no fill or outline of
    /// its own.
    ///
    /// #### Parameters
    ///
    /// - `source`: what it draws
    ///
    /// #### Returns
    ///
    /// the drawing
    public static DrawingShape of(DrawingGraphic source) {
        return new DrawingShape("rect", -1, -1, 0.75f, "", 0xffffff, -1, 12, false, MIDDLE, false, false,
                source, 0, false, NO_WARP, false, Paragraph.DIRECTION_INHERIT);
    }

    /// A copy with another source; null makes it a plain shape again.
    ///
    /// #### Parameters
    ///
    /// - `value`: the source
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withGraphic(DrawingGraphic value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, value, rotation, verticalText, warp, upwardText, textDirection).flowOf(this);
    }

    /// A copy turned to another angle.
    ///
    /// #### Parameters
    ///
    /// - `degrees`: clockwise, any value; it is reduced to 0 to 359
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withRotation(int degrees) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, degrees, verticalText, warp, upwardText, textDirection).flowOf(this);
    }

    /// A copy whose text runs top to bottom, or across again.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for vertical text
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withVerticalText(boolean value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, rotation, value, warp, false, textDirection).flowOf(this);
    }

    /// A copy whose paragraphs read in another direction.
    ///
    /// #### Parameters
    ///
    /// - `value`: `Paragraph.DIRECTION_RTL`, `Paragraph.DIRECTION_LTR` or
    ///   `Paragraph.DIRECTION_INHERIT`
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withTextDirection(int value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, warp, upwardText, value).flowOf(this);
    }

    /// Whether a line of the text reads right to left: the text's own direction when it has
    /// one, otherwise the direction of the line's first strong character.
    ///
    /// #### Parameters
    ///
    /// - `line`: a line of the text
    ///
    /// #### Returns
    ///
    /// true for right to left
    public boolean isRightToLeft(String line) {
        if (textDirection != Paragraph.DIRECTION_INHERIT) {
            return textDirection == Paragraph.DIRECTION_RTL;
        }
        return line != null && LayoutPainter.startsRtl(line);
    }

    /// A copy whose text runs vertically, bottom to top.
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withUpwardText() {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, rotation, true, warp, true, textDirection).flowOf(this);
    }

    /// The extra attributes the native and interchange formats store beside the shape:
    /// `rotation;vertical;source`, or null when there are none.
    String extraValue() {
        if (graphic == null && rotation == 0 && !verticalText && NO_WARP.equals(warp)) {
            return null;
        }
        return rotation + ";" + (upwardText ? 2 : verticalText ? 1 : 0) + (NO_WARP.equals(warp) ? "" : warp)
                + ";"
                + (graphic == null ? "" : graphic.encode());
    }

    /// A copy carrying what `extraValue` wrote; this when `v` is null or not one.
    DrawingShape withExtra(String v) {
        if (v == null) {
            return this;
        }
        int a = v.indexOf(';');
        int b = a < 0 ? -1 : v.indexOf(';', a + 1);
        if (b < 0) {
            return this;
        }
        try {
            return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                    textSize, bold, anchor, shadow, textBox,
                    DrawingGraphic.decode(v.substring(b + 1)), Integer.parseInt(v.substring(0, a)),
                    v.charAt(a + 1) == '1' || v.charAt(a + 1) == '2', a + 2 <= b ? v.substring(a + 2, b) : warp,
                    v.charAt(a + 1) == '2', textDirection).flowOf(this);
        } catch (NumberFormatException e) {
            return this;
        }
    }

    /// A copy whose text is bent by a WordArt transform.
    ///
    /// #### Parameters
    ///
    /// - `value`: `NO_WARP`, `ARCH_UP`, `ARCH_DOWN`, `WAVE` or `SLANT_UP`; anything else is
    /// `NO_WARP`
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingShape withWarp(String value) {
        return new DrawingShape(geometry, fill, line, lineWidth, text, textColor, textOutline,
                textSize, bold, anchor, shadow, textBox, graphic, rotation, verticalText, value, upwardText, textDirection).flowOf(this);
    }

    /// Whether a name is one of the warps.
    ///
    /// #### Parameters
    ///
    /// - `value`: the name
    ///
    /// #### Returns
    ///
    /// true for a warp, `NO_WARP` included
    public static boolean isWarp(String value) {
        return NO_WARP.equals(value) || ARCH_UP.equals(value) || ARCH_DOWN.equals(value)
                || WAVE.equals(value) || SLANT_UP.equals(value);
    }

    /// The vertical offset the warp gives a glyph, negative upward.
    ///
    /// #### Parameters
    ///
    /// - `t`: where the glyph's centre sits along its line, 0 at the left to 1 at the right
    ///
    /// - `height`: the shape's height
    ///
    /// #### Returns
    ///
    /// the offset, in the units of `height`
    public float warpOffset(float t, float height) {
        float u = Math.max(0, Math.min(1, t));
        if (ARCH_UP.equals(warp)) {
            return (float) (-height * 0.25 * Math.sin(Math.PI * u));
        }
        if (ARCH_DOWN.equals(warp)) {
            return (float) (height * 0.25 * Math.sin(Math.PI * u));
        }
        if (WAVE.equals(warp)) {
            return (float) (-height * 0.12 * Math.sin(2 * Math.PI * u));
        }
        if (SLANT_UP.equals(warp)) {
            return height * 0.25f * (0.5f - u) * 2;
        }
        return 0;
    }

    /// The DrawingML `a:prstTxWarp` preset of the warp, or null for none.
    String warpPreset() {
        if (ARCH_UP.equals(warp)) {
            return "textArchUp";
        }
        if (ARCH_DOWN.equals(warp)) {
            return "textArchDown";
        }
        if (WAVE.equals(warp)) {
            return "textWave1";
        }
        return SLANT_UP.equals(warp) ? "textSlantUp" : null;
    }

    /// The warp of a DrawingML `a:prstTxWarp` preset.
    static String warpOf(String preset) {
        if ("textArchUp".equals(preset) || "textArchUpPour".equals(preset)) {
            return ARCH_UP;
        }
        if ("textArchDown".equals(preset) || "textArchDownPour".equals(preset)) {
            return ARCH_DOWN;
        }
        if ("textWave1".equals(preset) || "textWave2".equals(preset)) {
            return WAVE;
        }
        return "textSlantUp".equals(preset) ? SLANT_UP : NO_WARP;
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

    /// Measures text at a given font size, for `fittedTextSize`.
    interface SizedMetrics {
        /// The widths of text in a font of `size` pixels.
        Widths at(int size);

        /// The height of one line in a font of `size` pixels.
        int lineHeight(int size);
    }

    /// The font size a text box's text is painted at, in pixels: `size` unless the text,
    /// wrapped to the box, runs past the box's bottom onto whatever follows it. Word sizes
    /// the box from its own font metrics, and the text it laid out on one line can wrap
    /// here when the fallback font is wider, painting its second line over the next
    /// block. Such text is shrunk until its wrapped lines fit the box again, or until it
    /// is no longer wrapped at all (a paragraph per line), whichever comes first. Shapes
    /// that are not text boxes, and text that fits, keep `size`.
    ///
    /// #### Parameters
    ///
    /// - `size`: the size the text asks for, in pixels
    /// - `innerWidth`: the box's width less its left and right insets
    /// - `innerHeight`: the box's height less its top and bottom insets
    /// - `m`: the measurements
    ///
    /// #### Returns
    ///
    /// the size to paint at
    int fittedTextSize(int size, float innerWidth, float innerHeight, SizedMetrics m) {
        if (!textBox || text.length() == 0 || innerWidth <= 0 || innerHeight <= 0) {
            return size;
        }
        int paragraphs = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                paragraphs++;
            }
        }
        int s = size;
        while (s > 4) {
            int n = lines(text, innerWidth, m.at(s)).size();
            if (n <= paragraphs || n * m.lineHeight(s) <= innerHeight) {
                return s;
            }
            s = Math.max(4, Math.min(s - 1, Math.round(s * 0.92f)));
        }
        return 4;
    }

    /// The text broken into lines no wider than `max`: at newlines, and between words.
    static List<String> lines(String text, float max, Widths w) {
        List<String> out = new ArrayList<String>();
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
                && textBox == s.textBox && rotation == s.rotation
                && verticalText == s.verticalText && upwardText == s.upwardText && warp.equals(s.warp)
                && textDirection == s.textDirection && chainSeq == s.chainSeq
                && (chainId == null ? s.chainId == null : chainId.equals(s.chainId))
                && (graphic == null ? s.graphic == null : graphic.equals(s.graphic));
    }

    @Override
    public int hashCode() {
        return ((geometry.hashCode() * 31 + fill) * 31 + line) * 31 + text.hashCode();
    }
}
