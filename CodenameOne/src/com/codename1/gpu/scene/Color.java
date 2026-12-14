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
package com.codename1.gpu.scene;

/// A colour with float channels, as three.js `Color`. Materials and lights
/// take `0xRRGGBB` ints; `getHex()` converts, so `material.color =
/// new Color().setHSL(0.6f, 1f, 0.5f).getHex()`.
public class Color {
    /// Red, 0 to 1.
    public float r = 1f;
    /// Green, 0 to 1.
    public float g = 1f;
    /// Blue, 0 to 1.
    public float b = 1f;

    /// Creates white.
    public Color() {
    }

    /// Creates a colour from `0xRRGGBB`.
    ///
    /// #### Parameters
    ///
    /// - `hex`: the colour
    public Color(int hex) {
        setHex(hex);
    }

    /// Creates a colour from channels.
    ///
    /// #### Parameters
    ///
    /// - `r`: red, 0 to 1
    ///
    /// - `g`: green, 0 to 1
    ///
    /// - `b`: blue, 0 to 1
    public Color(float r, float g, float b) {
        setRGB(r, g, b);
    }

    /// Sets the channels.
    ///
    /// #### Parameters
    ///
    /// - `r`: red
    ///
    /// - `g`: green
    ///
    /// - `b`: blue
    ///
    /// #### Returns
    ///
    /// this colour
    public Color setRGB(float r, float g, float b) {
        this.r = r;
        this.g = g;
        this.b = b;
        return this;
    }

    /// Sets from `0xRRGGBB`.
    ///
    /// #### Parameters
    ///
    /// - `hex`: the colour
    ///
    /// #### Returns
    ///
    /// this colour
    public Color setHex(int hex) {
        r = ((hex >> 16) & 0xff) / 255f;
        g = ((hex >> 8) & 0xff) / 255f;
        b = (hex & 0xff) / 255f;
        return this;
    }

    /// Returns `0xRRGGBB`, channels clamped to 0..1.
    ///
    /// #### Returns
    ///
    /// the colour
    public int getHex() {
        return channel(r) << 16 | channel(g) << 8 | channel(b);
    }

    private static int channel(float v) {
        return Math.round(Math.max(0f, Math.min(1f, v)) * 255f);
    }

    /// Sets from hue, saturation and lightness, each 0 to 1.
    ///
    /// #### Parameters
    ///
    /// - `h`: hue; wraps
    ///
    /// - `s`: saturation
    ///
    /// - `l`: lightness
    ///
    /// #### Returns
    ///
    /// this colour
    public Color setHSL(float h, float s, float l) {
        h = h - (float) Math.floor(h);
        s = Math.max(0f, Math.min(1f, s));
        l = Math.max(0f, Math.min(1f, l));
        if (s == 0f) {
            return setRGB(l, l, l);
        }
        float p = l <= 0.5f ? l * (1f + s) : l + s - l * s;
        float q = 2f * l - p;
        return setRGB(hue(q, p, h + 1f / 3f), hue(q, p, h), hue(q, p, h - 1f / 3f));
    }

    private static float hue(float p, float q, float t) {
        if (t < 0f) {
            t += 1f;
        }
        if (t > 1f) {
            t -= 1f;
        }
        if (t < 1f / 6f) {
            return p + (q - p) * 6f * t;
        }
        if (t < 0.5f) {
            return q;
        }
        if (t < 2f / 3f) {
            return p + (q - p) * 6f * (2f / 3f - t);
        }
        return p;
    }

    /// Writes hue, saturation and lightness into `target`'s x, y, z.
    ///
    /// #### Parameters
    ///
    /// - `target`: receives h, s, l
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getHSL(Vector3 target) {
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (min + max) / 2f;
        float d = max - min;
        if (d <= 0f) {
            return target.set(0f, 0f, l);
        }
        float s = l <= 0.5f ? d / (max + min) : d / (2f - max - min);
        float h;
        if (r >= g && r >= b) {
            h = (g - b) / d + (g < b ? 6f : 0f);
        } else if (g >= b) {
            h = (b - r) / d + 2f;
        } else {
            h = (r - g) / d + 4f;
        }
        return target.set(h / 6f, s, l);
    }

    /// Moves toward another colour.
    ///
    /// #### Parameters
    ///
    /// - `c`: the other colour
    ///
    /// - `t`: 0 keeps this colour, 1 takes `c`
    ///
    /// #### Returns
    ///
    /// this colour
    public Color lerp(Color c, float t) {
        return setRGB(r + (c.r - r) * t, g + (c.g - g) * t, b + (c.b - b) * t);
    }

    /// Scales every channel.
    ///
    /// #### Parameters
    ///
    /// - `s`: the factor
    ///
    /// #### Returns
    ///
    /// this colour
    public Color multiplyScalar(float s) {
        return setRGB(r * s, g * s, b * s);
    }

    /// Copies another colour.
    ///
    /// #### Parameters
    ///
    /// - `c`: the colour
    ///
    /// #### Returns
    ///
    /// this colour
    public Color copyFrom(Color c) {
        return setRGB(c.r, c.g, c.b);
    }

    /// Returns a new colour with the same channels.
    ///
    /// #### Returns
    ///
    /// the copy
    public Color copy() {
        return new Color(r, g, b);
    }
}
