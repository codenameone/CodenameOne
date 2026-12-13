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

/// One thing drawn on a laid out page: a piece of text, a filled or stroked rectangle, a line,
/// a picture or the box of an embedded component. Coordinates are in points from the page's top
/// left corner.
public final class LayoutItem {
    /// A piece of text: `text` drawn in `style` on `baseline`.
    public static final int TEXT = 0;

    /// A filled rectangle in `color`.
    public static final int FILL = 1;

    /// A straight line from (`x`, `y`) to (`x + width`, `y + height`) in `color`.
    public static final int LINE = 2;

    /// A picture filling the item's box.
    public static final int PICTURE = 3;

    /// The box an embedded component occupies.
    public static final int COMPONENT = 4;

    /// A watermark: `text` in `style`, drawn behind everything else on the page, turned about
    /// the centre of its box so it climbs from the lower left to the upper right.
    public static final int WATERMARK = 5;

    /// The angle a watermark is turned by, in radians: counter clockwise, along the diagonal
    /// of the page whose size is given.
    ///
    /// #### Parameters
    ///
    /// - `width`: the page width
    ///
    /// - `height`: the page height
    ///
    /// #### Returns
    ///
    /// the angle, negative for counter clockwise in a y-down space
    public static double watermarkAngle(float width, float height) {
        // CLDC's Math has no inverse trigonometry
        return -com.codename1.util.MathUtil.atan2(height, width);
    }

    /// What this item is: `TEXT`, `FILL`, `LINE`, `PICTURE`, `COMPONENT` or
    /// `WATERMARK`.
    public final int kind;

    /// The left edge.
    public final float x;

    /// The top edge; for text, the top of its line.
    public final float y;

    /// The width.
    public final float width;

    /// The height; for text, the height of its line.
    public final float height;

    /// For text, the y of the baseline it is drawn on.
    public final float baseline;

    /// For text, what is drawn; may be empty.
    public final String text;

    /// For text, its style; otherwise null.
    public final TextStyle style;

    /// For text, the id of the paragraph it belongs to, or null for generated text such as a
    /// list marker.
    public final String paragraphId;

    /// For text, the offset of its first character in the paragraph's text.
    public final int start;

    /// For a picture, the picture.
    public final Picture picture;

    /// For a component, the component.
    public final EmbeddedComponent component;

    /// For a fill or a line, its RGB color.
    public final int color;

    final String field;

    /// How far text is turned: 0, or 90 (a quarter clockwise, read top to bottom) or 270 (a
    /// quarter counterclockwise, read bottom to top). The box is the turned one, as it shows on
    /// the page; `unturned` gives the box the text is set in before it is turned.
    public final int turn;

    LayoutItem(int kind, float x, float y, float width, float height, float baseline, String text,
            TextStyle style, String paragraphId, int start, Picture picture,
            EmbeddedComponent component, int color, String field) {
        this(kind, x, y, width, height, baseline, text, style, paragraphId, start, picture,
                component, color, field, 0);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private LayoutItem(int kind, float x, float y, float width, float height, float baseline, String text,
            TextStyle style, String paragraphId, int start, Picture picture,
            EmbeddedComponent component, int color, String field, int turn) {
        this.turn = turn;
        this.kind = kind;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.baseline = baseline;
        this.text = text;
        this.style = style;
        this.paragraphId = paragraphId;
        this.start = start;
        this.picture = picture;
        this.component = component;
        this.color = color;
        this.field = field;
    }

    /// The color of a table gridline: a cell edge with no border, drawn on screen only when the
    /// view shows gridlines and never exported. Outside 0xRRGGBB so no real color equals it.
    static final int GRIDLINE = 0x1b0c4de;

    static LayoutItem fill(float x, float y, float w, float h, int color) {
        return new LayoutItem(FILL, x, y, w, h, 0, null, null, null, 0, null, null, color, null);
    }

    static LayoutItem line(float x, float y, float w, float h, int color) {
        return new LayoutItem(LINE, x, y, w, h, 0, null, null, null, 0, null, null, color, null);
    }

    /// The first characters of a text item, as a build that delivers text a letter or a word
    /// at a time shows it partway. Its width shrinks in proportion.
    ///
    /// #### Parameters
    ///
    /// - `count`: how many characters to keep
    ///
    /// #### Returns
    ///
    /// the shortened item, or this one when it is not text or already that short
    public LayoutItem prefix(int count) {
        if (kind != TEXT || text == null || count >= text.length()) {
            return this;
        }
        int n = Math.max(0, count);
        float w = text.length() == 0 ? 0 : width * n / text.length();
        return new LayoutItem(kind, x, y, w, height, baseline, text.substring(0, n), style,
                paragraphId, start, picture, component, color, field, turn);
    }

    /// The characters `from` up to `to` of a text item, as a build delivering text a word or a
    /// letter at a time paints the unit that is arriving. Its left edge and width move in
    /// proportion.
    ///
    /// #### Parameters
    ///
    /// - `from`: the first character to keep
    ///
    /// - `to`: the character after the last one to keep
    ///
    /// #### Returns
    ///
    /// the slice, or this item when it is not text or the slice is all of it
    public LayoutItem slice(int from, int to) {
        if (kind != TEXT || text == null) {
            return this;
        }
        int a = Math.max(0, Math.min(from, text.length()));
        int b = Math.max(a, Math.min(to, text.length()));
        if (a == 0 && b == text.length()) {
            return this;
        }
        float per = text.length() == 0 ? 0 : width / text.length();
        return new LayoutItem(kind, x + per * a, y, per * (b - a), height, baseline,
                text.substring(a, b), style, paragraphId, start + a, picture, component, color,
                field, turn);
    }

    /// A fill or a line cut to the horizontal span from `left` to `right`, as the shading
    /// and underlines of text a build has partly delivered are painted.
    ///
    /// #### Parameters
    ///
    /// - `left`: the span's left edge
    ///
    /// - `right`: the span's right edge
    ///
    /// #### Returns
    ///
    /// the cut item, this item when it is neither a fill nor a line or lies inside the span,
    /// or null when it lies outside it
    public LayoutItem within(float left, float right) {
        if (kind != FILL && kind != LINE) {
            return this;
        }
        float l = Math.max(x, left);
        float r = Math.min(x + width, right);
        if (r <= l) {
            return null;
        }
        if (Float.compare(l, x) == 0 && Float.compare(r, x + width) == 0) { // unchanged bounds
            return this;
        }
        return new LayoutItem(kind, l, y, r - l, height, baseline, text, style, paragraphId,
                start, picture, component, color, field, turn);
    }

    LayoutItem moved(float dx, float dy) {
        return new LayoutItem(kind, x + dx, y + dy, width, height, baseline + dy, text, style,
                paragraphId, start, picture, component, color, field, turn);
    }

    /// A copy turned a quarter about the content box it sits in, placed in that box's turned
    /// frame. Text and pictures are marked turned, and are drawn turned with the line; a fill
    /// or a line simply takes the turned box.
    ///
    /// #### Parameters
    ///
    /// - `clockwise`: true for top to bottom, false for bottom to top
    ///
    /// - `across`: the turned box's extent along the lines, its height on the page
    ///
    /// - `thickness`: the turned box's extent across the lines, its width on the page
    LayoutItem turned(boolean clockwise, float across, float thickness) {
        float nx = clockwise ? thickness - y - height : y;
        float ny = clockwise ? x : across - x - width;
        int t = kind == TEXT || kind == PICTURE ? (clockwise ? 90 : 270) : 0;
        return new LayoutItem(kind, nx, ny, height, width, ny + (baseline - y), text, style,
                paragraphId, start, picture, component, color, field, t);
    }

    /// The distance along a turned item's line from the line's start to a page point: down the
    /// item for top to bottom text, up it for bottom to top. For an item that is not turned,
    /// the distance from its left edge.
    ///
    /// #### Parameters
    ///
    /// - `px`: the point's x
    ///
    /// - `py`: the point's y
    ///
    /// #### Returns
    ///
    /// the distance in points
    public float along(float px, float py) {
        if (turn == 90) {
            return py - y;
        }
        if (turn == 270) {
            return y + height - py;
        }
        return px - x;
    }

    /// The upright box the text of a turned item is set in, centred where the turned box is;
    /// the item itself when it is not turned.
    LayoutItem unturned() {
        if (turn == 0) {
            return this;
        }
        float cx = x + width / 2;
        float cy = y + height / 2;
        float ux = cx - height / 2;
        float uy = cy - width / 2;
        return new LayoutItem(kind, ux, uy, height, width, uy + (baseline - y), text, style,
                paragraphId, start, picture, component, color, field, 0);
    }

    /// A copy that belongs to no paragraph, for repeated page furniture the caret never enters.
    LayoutItem detached() {
        return new LayoutItem(kind, x, y, width, height, baseline, text, style, null, start,
                picture, component, color, field, turn);
    }

    LayoutItem withText(String value) {
        return new LayoutItem(kind, x, y, width, height, baseline, value, style, paragraphId,
                start, picture, component, color, field, turn);
    }

    LayoutItem withBox(float nx, float ny, float w, float h) {
        return new LayoutItem(kind, nx, ny, w, h, baseline, text, style, paragraphId, start,
                picture, component, color, field, turn);
    }
}
