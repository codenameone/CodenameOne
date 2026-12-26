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

/// How a picture is shown beyond its size and placement: cropping, a border, transparency,
/// brightness and contrast corrections, a grayscale recoloring and a drop shadow. Immutable;
/// the `with` methods return copies. Every value is a whole number (the border width a whole
/// number of quarter points) so that it reads back from DOCX, ODT and the native format
/// exactly as it was written.
public final class PictureFormat {
    /// The format of an untouched picture.
    public static final PictureFormat NONE = new PictureFormat(0, 0, 0, 0, -1, 0, 0, 0, 0, false,
            false);

    /// Percent of the image cut away on the left, 0 to 90.
    public final int cropLeft;

    /// Percent of the image cut away at the top, 0 to 90.
    public final int cropTop;

    /// Percent of the image cut away on the right; left plus right is at most 90.
    public final int cropRight;

    /// Percent of the image cut away at the bottom; top plus bottom is at most 90.
    public final int cropBottom;

    /// The border color as `0xRRGGBB`, or -1 for no border.
    public final int borderColor;

    /// The border width in points, 0 to 12.
    public final float borderWidth;

    /// Percent transparency, 0 (opaque) to 100.
    public final int transparency;

    /// Brightness correction in percent, -100 to 100.
    public final int brightness;

    /// Contrast correction in percent, -100 to 100.
    public final int contrast;

    /// Whether the image is recolored to shades of gray.
    public final boolean grayscale;

    /// Whether the picture casts a drop shadow.
    public final boolean shadow;

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private PictureFormat(int cropLeft, int cropTop, int cropRight, int cropBottom,
            int borderColor, float borderWidth, int transparency, int brightness, int contrast,
            boolean grayscale, boolean shadow) {
        int l = clamp(cropLeft, 0, 90);
        int t = clamp(cropTop, 0, 90);
        this.cropLeft = l;
        this.cropTop = t;
        this.cropRight = clamp(cropRight, 0, 90 - l);
        this.cropBottom = clamp(cropBottom, 0, 90 - t);
        float w = Float.isNaN(borderWidth) ? 0 : Math.max(0, Math.min(12, borderWidth));
        float quarters = Math.round(w * 4) / 4f;
        this.borderColor = borderColor < 0 || quarters <= 0 ? -1 : borderColor & 0xffffff;
        this.borderWidth = this.borderColor < 0 ? 0 : quarters;
        this.transparency = clamp(transparency, 0, 100);
        this.brightness = clamp(brightness, -100, 100);
        this.contrast = clamp(contrast, -100, 100);
        this.grayscale = grayscale;
        this.shadow = shadow;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /// A copy cropped by the given percentages of the image.
    ///
    /// #### Parameters
    ///
    /// - `left`: percent cut from the left
    ///
    /// - `top`: percent cut from the top
    ///
    /// - `right`: percent cut from the right
    ///
    /// - `bottom`: percent cut from the bottom
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withCrop(int left, int top, int right, int bottom) {
        return new PictureFormat(left, top, right, bottom, borderColor, borderWidth, transparency,
                brightness, contrast, grayscale, shadow);
    }

    /// A copy with another border.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`, or -1 for none
    ///
    /// - `width`: points
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withBorder(int color, float width) {
        return new PictureFormat(cropLeft, cropTop, cropRight, cropBottom, color, width,
                transparency, brightness, contrast, grayscale, shadow);
    }

    /// A copy with another transparency.
    ///
    /// #### Parameters
    ///
    /// - `percent`: 0 (opaque) to 100
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withTransparency(int percent) {
        return new PictureFormat(cropLeft, cropTop, cropRight, cropBottom, borderColor,
                borderWidth, percent, brightness, contrast, grayscale, shadow);
    }

    /// A copy with other corrections.
    ///
    /// #### Parameters
    ///
    /// - `bright`: brightness percent, -100 to 100
    ///
    /// - `contr`: contrast percent, -100 to 100
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withCorrections(int bright, int contr) {
        return new PictureFormat(cropLeft, cropTop, cropRight, cropBottom, borderColor,
                borderWidth, transparency, bright, contr, grayscale, shadow);
    }

    /// A copy recolored, or not, to gray.
    ///
    /// #### Parameters
    ///
    /// - `gray`: true for grayscale
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withGrayscale(boolean gray) {
        return new PictureFormat(cropLeft, cropTop, cropRight, cropBottom, borderColor,
                borderWidth, transparency, brightness, contrast, gray, shadow);
    }

    /// A copy with or without a drop shadow.
    ///
    /// #### Parameters
    ///
    /// - `on`: true for a shadow
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureFormat withShadow(boolean on) {
        return new PictureFormat(cropLeft, cropTop, cropRight, cropBottom, borderColor,
                borderWidth, transparency, brightness, contrast, grayscale, on);
    }

    /// Whether this is the untouched format.
    ///
    /// #### Returns
    ///
    /// true when equal to `NONE`
    public boolean isNone() {
        return equals(NONE);
    }

    /// Whether any part of the image is cropped away.
    ///
    /// #### Returns
    ///
    /// true when a crop is set
    public boolean isCropped() {
        return cropLeft + cropTop + cropRight + cropBottom > 0;
    }

    /// Whether the image pixels themselves change; transparency is excluded, as a canvas applies
    /// it as alpha.
    ///
    /// #### Returns
    ///
    /// true when brightness, contrast or grayscale is set
    public boolean recolors() {
        return grayscale || brightness != 0 || contrast != 0;
    }

    /// Applies the corrections and recoloring to one `0xAARRGGBB` pixel.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the pixel
    ///
    /// #### Returns
    ///
    /// the adjusted pixel
    public int recolor(int argb) {
        int r = (argb >> 16) & 0xff;
        int g = (argb >> 8) & 0xff;
        int b = argb & 0xff;
        if (grayscale) {
            int y = (r * 299 + g * 587 + b * 114) / 1000;
            r = y;
            g = y;
            b = y;
        }
        r = adjust(r);
        g = adjust(g);
        b = adjust(b);
        return (argb & 0xff000000) | (r << 16) | (g << 8) | b;
    }

    private int adjust(int c) {
        // contrast scales around mid gray, brightness then moves toward white or black
        int v = 128 + (c - 128) * (100 + contrast) / 100;
        v = brightness >= 0 ? v + (255 - v) * brightness / 100 : v + v * brightness / 100;
        return clamp(v, 0, 255);
    }

    /// Two formats are equal when every value is.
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
        if (!(o instanceof PictureFormat)) {
            return false;
        }
        PictureFormat f = (PictureFormat) o;
        return cropLeft == f.cropLeft && cropTop == f.cropTop && cropRight == f.cropRight
                && cropBottom == f.cropBottom && borderColor == f.borderColor
                && Float.floatToIntBits(borderWidth) == Float.floatToIntBits(f.borderWidth)
                && transparency == f.transparency && brightness == f.brightness
                && contrast == f.contrast && grayscale == f.grayscale && shadow == f.shadow;
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        int h = cropLeft;
        h = h * 31 + cropTop;
        h = h * 31 + cropRight;
        h = h * 31 + cropBottom;
        h = h * 31 + borderColor;
        h = h * 31 + Float.floatToIntBits(borderWidth);
        h = h * 31 + transparency;
        h = h * 31 + brightness;
        h = h * 31 + contrast;
        h = h * 31 + (grayscale ? 1 : 0);
        return h * 31 + (shadow ? 1 : 0);
    }
}
