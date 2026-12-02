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
package com.codename1.presentation;

/// How the outline of a shape, or a line or connector, is drawn.
public final class LineStyle {
    /// A solid line.
    public static final String SOLID = "solid";

    /// A dashed line.
    public static final String DASH = "dash";

    /// A dotted line.
    public static final String DOT = "dot";

    /// No arrowhead.
    public static final String ARROW_NONE = "none";

    /// A filled triangle arrowhead.
    public static final String ARROW_TRIANGLE = "triangle";

    /// An open, two-stroke arrowhead.
    public static final String ARROW_OPEN = "arrow";

    /// A round dot at the end.
    public static final String ARROW_OVAL = "oval";

    /// No outline.
    public static final LineStyle NONE = new LineStyle(0, 0, SOLID, 0, ARROW_NONE, ARROW_NONE);

    /// The color as 0xRRGGBB.
    public final int color;

    /// The width in points; 0 draws nothing.
    public final float width;

    /// `SOLID`, `DASH` or `DOT`.
    public final String dash;

    /// The opacity, 0 to 1.
    public final float alpha;

    /// The arrowhead at the start of a line.
    public final String head;

    /// The arrowhead at the end of a line.
    public final String tail;

    /// An opaque solid outline.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    ///
    /// - `width`: points
    public LineStyle(int color, float width) {
        this(color, width, SOLID, 1, ARROW_NONE, ARROW_NONE);
    }

    /// A line style.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    ///
    /// - `width`: points
    ///
    /// - `dash`: `SOLID`, `DASH` or `DOT`
    ///
    /// - `alpha`: 0 to 1
    ///
    /// - `head`: the start arrowhead
    ///
    /// - `tail`: the end arrowhead
    public LineStyle(int color, float width, String dash, float alpha, String head,
            String tail) {
        this.color = color & 0xffffff;
        this.width = width < 0 ? 0 : width;
        this.dash = DASH.equals(dash) || DOT.equals(dash) ? dash : SOLID;
        this.alpha = alpha < 0 ? 0 : alpha > 1 ? 1 : alpha;
        this.head = arrow(head);
        this.tail = arrow(tail);
    }

    private static String arrow(String s) {
        return ARROW_TRIANGLE.equals(s) || ARROW_OPEN.equals(s) || ARROW_OVAL.equals(s) ? s
                : ARROW_NONE;
    }

    /// This style with arrowheads.
    ///
    /// #### Parameters
    ///
    /// - `start`: the start arrowhead
    ///
    /// - `end`: the end arrowhead
    ///
    /// #### Returns
    ///
    /// the style
    public LineStyle withArrows(String start, String end) {
        return new LineStyle(color, width, dash, alpha, start, end).keep(colorSource).extras(this);
    }

    /// This style with a dash pattern.
    ///
    /// #### Parameters
    ///
    /// - `value`: `SOLID`, `DASH` or `DOT`
    ///
    /// #### Returns
    ///
    /// the style
    public LineStyle withDash(String value) {
        return new LineStyle(color, width, value, alpha, head, tail).keep(colorSource).extras(this);
    }

    /// True when the line draws something.
    ///
    /// #### Returns
    ///
    /// true for a positive width and opacity
    public boolean isVisible() {
        return width > 0 && alpha > 0;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof LineStyle)) {
            return false;
        }
        LineStyle l = (LineStyle) o;
        return color == l.color && Float.floatToIntBits(width) == Float.floatToIntBits(l.width) && dash.equals(l.dash) && Float.floatToIntBits(alpha) == Float.floatToIntBits(l.alpha)
                && head.equals(l.head) && tail.equals(l.tail) && same(join, l.join)
                && Float.floatToIntBits(miterLimit) == Float.floatToIntBits(l.miterLimit)
                && ends == l.ends && same(headWidth, l.headWidth) && same(headLength, l.headLength)
                && same(tailWidth, l.tailWidth) && same(tailLength, l.tailLength);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    public int hashCode() {
        return (color * 31 + Float.floatToIntBits(width)) * 31 + dash.hashCode()
                + head.hashCode() * 7 + tail.hashCode();
    }

    // the source's spelling of the color (a theme color with its modifiers), or null; set
    // only on a fresh copy, before anyone else holds it
    private String colorSource;

    private LineStyle keep(String src) {
        colorSource = src;
        return this;
    }

    /// This line remembering how its file spelled the color: a theme color and its
    /// modifiers, as a DrawingML color element. A line made from this one with another
    /// color or opacity forgets it, so it is never stale; a save writes it in place of the
    /// resolved color.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the color element, such as `<a:schemeClr val="accent1"/>`
    ///
    /// #### Returns
    ///
    /// the line
    public LineStyle withColorSource(String xml) {
        return new LineStyle(color, width, dash, alpha, head, tail).keep(xml).extras(this);
    }

    /// The color element the file spelled this line's color with, or null; see
    /// [#withColorSource(String)].
    ///
    /// #### Returns
    ///
    /// the DrawingML color element, or null
    public String getColorSource() {
        return colorSource;
    }

    /// A mitered corner, cut off past the miter limit.
    public static final String JOIN_MITER = "miter";

    /// A rounded corner.
    public static final String JOIN_ROUND = "round";

    /// A beveled corner.
    public static final String JOIN_BEVEL = "bevel";

    /// A small arrowhead width or length.
    public static final String SIZE_SMALL = "sm";

    /// A medium arrowhead width or length, the default.
    public static final String SIZE_MEDIUM = "med";

    /// A large arrowhead width or length.
    public static final String SIZE_LARGE = "lg";

    // the corner join (null when the source names none), its miter limit as a multiple of
    // the width (0 when unnamed), whether the line ends are stated, and their sizes (null
    // when a size is unstated); set only on a fresh copy, before anyone else holds it
    private String join;
    private float miterLimit;
    private boolean ends;
    private String headWidth;
    private String headLength;
    private String tailWidth;
    private String tailLength;

    private LineStyle extras(LineStyle from) {
        join = from.join;
        miterLimit = from.miterLimit;
        ends = from.ends;
        headWidth = from.headWidth;
        headLength = from.headLength;
        tailWidth = from.tailWidth;
        tailLength = from.tailLength;
        return this;
    }

    private static String size(String s) {
        return SIZE_SMALL.equals(s) || SIZE_MEDIUM.equals(s) || SIZE_LARGE.equals(s) ? s : null;
    }

    /// This style with a corner join.
    ///
    /// #### Parameters
    ///
    /// - `value`: `JOIN_MITER`, `JOIN_ROUND`, `JOIN_BEVEL`, or null for the default
    ///
    /// - `limit`: for a miter, how far past the width a corner may reach before it is cut
    ///   off, as a multiple of the width; 0 for the default
    ///
    /// #### Returns
    ///
    /// the style
    public LineStyle withJoin(String value, float limit) {
        LineStyle l = new LineStyle(color, width, dash, alpha, head, tail).keep(colorSource)
                .extras(this);
        l.join = JOIN_MITER.equals(value) || JOIN_ROUND.equals(value) || JOIN_BEVEL.equals(value)
                ? value : null;
        l.miterLimit = JOIN_MITER.equals(l.join) && limit > 0 ? limit : 0;
        return l;
    }

    /// This style with its line ends stated, with arrowhead sizes.
    ///
    /// #### Parameters
    ///
    /// - `headW`: the start arrowhead width, `SIZE_SMALL`, `SIZE_MEDIUM`, `SIZE_LARGE` or null
    ///
    /// - `headL`: the start arrowhead length
    ///
    /// - `tailW`: the end arrowhead width
    ///
    /// - `tailL`: the end arrowhead length
    ///
    /// #### Returns
    ///
    /// the style
    public LineStyle withEnds(String headW, String headL, String tailW, String tailL) {
        LineStyle l = new LineStyle(color, width, dash, alpha, head, tail).keep(colorSource)
                .extras(this);
        l.ends = true;
        l.headWidth = size(headW);
        l.headLength = size(headL);
        l.tailWidth = size(tailW);
        l.tailLength = size(tailL);
        return l;
    }

    /// The corner join.
    ///
    /// #### Returns
    ///
    /// `JOIN_MITER`, `JOIN_ROUND`, `JOIN_BEVEL`, or null when none is stated
    public String getJoin() {
        return join;
    }

    /// The miter limit.
    ///
    /// #### Returns
    ///
    /// a multiple of the width, or 0 when none is stated
    public float getMiterLimit() {
        return miterLimit;
    }

    /// Whether the line ends are stated, even as no arrowhead.
    ///
    /// #### Returns
    ///
    /// true when stated
    public boolean hasEnds() {
        return ends;
    }

    /// The start arrowhead width.
    ///
    /// #### Returns
    ///
    /// `SIZE_SMALL`, `SIZE_MEDIUM`, `SIZE_LARGE`, or null when unstated
    public String getHeadWidth() {
        return headWidth;
    }

    /// The start arrowhead length.
    ///
    /// #### Returns
    ///
    /// a size, or null when unstated
    public String getHeadLength() {
        return headLength;
    }

    /// The end arrowhead width.
    ///
    /// #### Returns
    ///
    /// a size, or null when unstated
    public String getTailWidth() {
        return tailWidth;
    }

    /// The end arrowhead length.
    ///
    /// #### Returns
    ///
    /// a size, or null when unstated
    public String getTailLength() {
        return tailLength;
    }
}
