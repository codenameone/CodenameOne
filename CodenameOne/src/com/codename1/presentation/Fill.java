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

import com.codename1.wordprocessing.Picture;

/// How the inside of a shape or a slide's background is painted: nothing, one color, a
/// two-color linear gradient, or a picture stretched over the area.
public final class Fill {
    /// Nothing is painted; whatever is behind shows through.
    public static final int NONE = 0;

    /// One color.
    public static final int SOLID = 1;

    /// A linear gradient from `color` to `color2` along `angle`.
    public static final int GRADIENT = 2;

    /// A picture stretched over the area.
    public static final int PICTURE = 3;

    /// No fill.
    public static final Fill NO_FILL = new Fill(NONE, 0, 0, 0, 1, null);

    /// The kind: `NONE`, `SOLID`, `GRADIENT` or `PICTURE`.
    public final int kind;

    /// The color as 0xRRGGBB, the gradient's start.
    public final int color;

    /// The gradient's end color as 0xRRGGBB.
    public final int color2;

    /// The gradient's direction in degrees: 0 runs left to right, 90 top to bottom.
    public final float angle;

    /// The opacity, from 0 (invisible) to 1 (opaque).
    public final float alpha;

    /// The picture of a `PICTURE` fill, or null.
    public final Picture picture;

    /// How a `PICTURE` fill repeats, or null when the picture is stretched over the area: the
    /// horizontal and vertical scale of each tile (1 is the picture's own size), the offset of
    /// the first tile in points, horizontally and vertically, and then 1 for each mirrored
    /// direction (horizontal, vertical) of every other tile, else 0. The alignment the first
    /// tile is placed against is [#tileAlign].
    private final float[] tile;

    /// The corner or edge a tiled picture fill aligns its first tile to (`tl`, `ctr`...), or
    /// null when the fill does not tile.
    public final String tileAlign;

    private Fill(int kind, int color, int color2, float angle, float alpha, Picture picture) {
        this(kind, color, color2, angle, alpha, picture, null, null);
    }

    // the source's spelling of a solid color (a theme color with its modifiers), or null
    private final String colorSource;

    private Fill(int kind, int color, int color2, float angle, float alpha, Picture picture,
            float[] tile, String tileAlign) {
        this(kind, color, color2, angle, alpha, picture, tile, tileAlign, null);
    }

    private Fill(int kind, int color, int color2, float angle, float alpha, Picture picture,
            float[] tile, String tileAlign, String colorSource) {
        this(kind, color, color2, angle, alpha, picture, tile, tileAlign, colorSource, null);
    }

    // the source's gradient (every stop with its color as spelled, and the direction), or null
    private final String gradientSource;

    private Fill(int kind, int color, int color2, float angle, float alpha, Picture picture,
            float[] tile, String tileAlign, String colorSource, String gradientSource) {
        this.colorSource = colorSource;
        this.gradientSource = gradientSource;
        this.tile = tile == null ? null : copy(tile);
        this.tileAlign = tile == null ? null : tileAlign;
        this.kind = kind;
        this.color = color & 0xffffff;
        this.color2 = color2 & 0xffffff;
        this.angle = angle;
        this.alpha = alpha < 0 ? 0 : alpha > 1 ? 1 : alpha;
        this.picture = picture;
    }

    /// An opaque solid fill.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    ///
    /// #### Returns
    ///
    /// the fill
    public static Fill solid(int color) {
        return new Fill(SOLID, color, color, 0, 1, null);
    }

    /// A linear gradient.
    ///
    /// #### Parameters
    ///
    /// - `from`: the start color, 0xRRGGBB
    ///
    /// - `to`: the end color
    ///
    /// - `angle`: degrees; 0 runs left to right, 90 top to bottom
    ///
    /// #### Returns
    ///
    /// the fill
    public static Fill gradient(int from, int to, float angle) {
        return new Fill(GRADIENT, from, to, angle, 1, null);
    }

    /// A gradient through several colors, linear along `angle` or radial from the centre
    /// of the area out to its corners.
    ///
    /// #### Parameters
    ///
    /// - `positions`: where each stop sits, 0 to 1, in rising order
    ///
    /// - `colors`: each stop's color, 0xRRGGBB, as many as `positions` and at least two
    ///
    /// - `angle`: degrees for a linear gradient; 0 runs left to right, 90 top to bottom
    ///
    /// - `radial`: true for a radial gradient, whose first stop is at the centre
    ///
    /// #### Returns
    ///
    /// the fill
    public static Fill gradient(float[] positions, int[] colors, float angle, boolean radial) {
        if (positions == null || colors == null || positions.length != colors.length
                || colors.length < 2) {
            throw new IllegalArgumentException("A gradient needs two or more matching stops");
        }
        Fill f = new Fill(GRADIENT, colors[0], colors[colors.length - 1], angle, 1, null);
        float[] pos = new float[positions.length];
        float last = 0;
        for (int i = 0; i < pos.length; i++) {
            float v = positions[i] != positions[i] ? last : Math.max(last, Math.min(1, positions[i]));
            pos[i] = v;
            last = v;
        }
        int[] cols = new int[colors.length];
        for (int i = 0; i < cols.length; i++) {
            cols[i] = colors[i] & 0xffffff;
        }
        if (cols.length > 2 || pos[0] != 0 || pos[pos.length - 1] != 1 || radial) {
            f.stopPositions = pos;
            f.stopColors = cols;
        }
        f.radial = radial;
        return f;
    }

    // set only on a fresh copy, before anyone else holds it; null for a plain two-color
    // gradient from 0 to 1
    private float[] stopPositions;
    private int[] stopColors;
    private boolean radial;

    private Fill keep(Fill c) {
        c.stopPositions = stopPositions;
        c.stopColors = stopColors;
        c.radial = radial;
        return c;
    }

    /// True for a radial gradient, painted from the centre of the area outwards.
    ///
    /// #### Returns
    ///
    /// true when radial
    public boolean isRadial() {
        return radial;
    }

    /// Where each of the gradient's stops sits, 0 to 1.
    ///
    /// #### Returns
    ///
    /// a copy of the positions; `{0, 1}` for a plain two-color gradient
    public float[] getStopPositions() {
        if (stopPositions == null) {
            return new float[] {0, 1};
        }
        float[] r = new float[stopPositions.length];
        System.arraycopy(stopPositions, 0, r, 0, r.length);
        return r;
    }

    /// The color of each of the gradient's stops, 0xRRGGBB.
    ///
    /// #### Returns
    ///
    /// a copy of the colors; `color` and `color2` for a plain two-color gradient
    public int[] getStopColors() {
        if (stopColors == null) {
            return new int[] {color, color2};
        }
        int[] r = new int[stopColors.length];
        System.arraycopy(stopColors, 0, r, 0, r.length);
        return r;
    }

    /// True when the gradient is more than its two end colors running 0 to 1 in a line.
    ///
    /// #### Returns
    ///
    /// true for extra stops or a radial gradient
    public boolean hasStops() {
        return stopPositions != null || radial;
    }

    /// The gradient's color at a position.
    ///
    /// #### Parameters
    ///
    /// - `t`: 0 to 1 along the gradient
    ///
    /// #### Returns
    ///
    /// 0xRRGGBB
    public int colorAt(float t) {
        float[] pos = getStopPositions();
        int[] cols = getStopColors();
        if (t <= pos[0]) {
            return cols[0];
        }
        for (int i = 1; i < pos.length; i++) {
            if (t <= pos[i]) {
                float span = pos[i] - pos[i - 1];
                float f = span <= 0 ? 1 : (t - pos[i - 1]) / span;
                return SlideRenderer.mix(cols[i - 1], cols[i], f);
            }
        }
        return cols[cols.length - 1];
    }

    /// A picture fill.
    ///
    /// #### Parameters
    ///
    /// - `picture`: the picture, not null
    ///
    /// #### Returns
    ///
    /// the fill
    public static Fill picture(Picture picture) {
        if (picture == null) {
            throw new IllegalArgumentException("A picture fill needs a picture");
        }
        return new Fill(PICTURE, 0xffffff, 0xffffff, 0, 1, picture);
    }

    /// This fill at another opacity.
    ///
    /// #### Parameters
    ///
    /// - `value`: 0 to 1
    ///
    /// #### Returns
    ///
    /// the fill
    public Fill withAlpha(float value) {
        return keep(new Fill(kind, color, color2, angle, value, picture, tile, tileAlign));
    }

    private static float[] copy(float[] in) {
        if (in.length != 6) {
            throw new IllegalArgumentException("A tile is six numbers");
        }
        float[] out = new float[6];
        System.arraycopy(in, 0, out, 0, 6);
        return out;
    }

    /// This picture fill repeated as tiles instead of stretched.
    ///
    /// #### Parameters
    ///
    /// - `tile`: horizontal scale, vertical scale, horizontal offset (points), vertical offset
    ///   (points), 1 to mirror every other tile horizontally else 0, the same vertically; or
    ///   null to stretch
    ///
    /// - `align`: the corner or edge of the first tile (`tl`, `t`, `ctr`...), or null for `tl`
    ///
    /// #### Returns
    ///
    /// the fill
    public Fill withTile(float[] tile, String align) {
        return keep(new Fill(kind, color, color2, angle, alpha, picture, tile,
                align == null ? "tl" : align));
    }

    /// How the picture repeats, or null when it is stretched; see [#withTile(float[], String)].
    ///
    /// #### Returns
    ///
    /// a copy of the six tile numbers, or null
    public float[] getTile() {
        return tile == null ? null : copy(tile);
    }

    /// This solid fill remembering how its file spelled the color: a theme color and its
    /// modifiers (`lumMod`, `tint`, `alpha`...), as a DrawingML color element. A fill made
    /// from this one with another color or opacity forgets it, so it is never stale; a save
    /// writes it in place of the resolved color, and the theme resolves it again.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the color element, such as `<a:schemeClr val="accent1"/>`
    ///
    /// #### Returns
    ///
    /// the fill
    public Fill withColorSource(String xml) {
        return keep(new Fill(kind, color, color2, angle, alpha, picture, tile, tileAlign,
                kind == SOLID ? xml : null));
    }

    /// The color element the file spelled this solid fill's color with, or null; see
    /// [#withColorSource(String)].
    ///
    /// #### Returns
    ///
    /// the DrawingML color element, or null
    public String getColorSource() {
        return colorSource;
    }

    /// This gradient fill remembering how its file spelled the gradient: the content of the
    /// DrawingML `a:gradFill` element, every stop with its position and its color as read
    /// (theme colors with `tint`, `hueMod`... modifiers included) and the direction. The model
    /// keeps only the first and last stop; a fill made from this one with other stops, angle
    /// or opacity forgets the source, so it is never stale, and a save writes it in place of
    /// the two resolved stops.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the gradient's content, such as `<a:gsLst>...</a:gsLst><a:lin ang="0"/>`
    ///
    /// #### Returns
    ///
    /// the fill
    public Fill withGradientSource(String xml) {
        return keep(new Fill(kind, color, color2, angle, alpha, picture, tile, tileAlign, colorSource,
                kind == GRADIENT ? xml : null));
    }

    /// The content of the `a:gradFill` element this gradient was read from, or null; see
    /// [#withGradientSource(String)].
    ///
    /// #### Returns
    ///
    /// the DrawingML gradient content, or null
    public String getGradientSource() {
        return gradientSource;
    }

    /// True when the fill paints something.
    ///
    /// #### Returns
    ///
    /// true unless the fill is `NONE` or fully transparent
    public boolean isVisible() {
        return kind != NONE && alpha > 0;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Fill)) {
            return false;
        }
        Fill f = (Fill) o;
        return kind == f.kind && color == f.color && color2 == f.color2 && Float.floatToIntBits(angle) == Float.floatToIntBits(f.angle)
                && Float.floatToIntBits(alpha) == Float.floatToIntBits(f.alpha) && (picture == null ? f.picture == null
                : picture.equals(f.picture)) && java.util.Arrays.equals(tile, f.tile)
                && (tileAlign == null ? f.tileAlign == null : tileAlign.equals(f.tileAlign))
                && radial == f.radial && java.util.Arrays.equals(stopPositions, f.stopPositions)
                && java.util.Arrays.equals(stopColors, f.stopColors);
    }

    @Override
    public int hashCode() {
        return ((kind * 31 + color) * 31 + color2) * 31 + Float.floatToIntBits(angle)
                + 31 * Float.floatToIntBits(alpha)
                + (picture == null ? 0 : picture.hashCode());
    }

    @Override
    public String toString() {
        return "Fill[" + kind + " #" + Integer.toHexString(color) + "]";
    }
}
