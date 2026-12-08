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

/// An outer drop shadow cast by a shape: how far it falls and in which direction, how soft
/// its edge is, and its color. Immutable.
public final class Shadow {
    /// The shadow presentation programs give a shape by default: 3 points down and to the
    /// right, 4 points of blur, black at 40%.
    public static final Shadow DEFAULT = new Shadow(3, 45, 4, 0x000000, 0.4f);

    /// How far the shadow falls from the shape, in points.
    public final float distance;

    /// The direction it falls in, degrees clockwise from pointing right: 90 is straight down.
    public final float angle;

    /// The width of its soft edge, in points; 0 is a hard edge.
    public final float blur;

    /// Its color, 0xRRGGBB.
    public final int color;

    /// Its opacity, 0 to 1.
    public final float opacity;

    /// A shadow.
    ///
    /// #### Parameters
    ///
    /// - `distance`: points from the shape, negative taken as 0
    ///
    /// - `angle`: degrees clockwise from pointing right
    ///
    /// - `blur`: soft edge in points, negative taken as 0
    ///
    /// - `color`: 0xRRGGBB
    ///
    /// - `opacity`: 0 to 1
    public Shadow(float distance, float angle, float blur, int color, float opacity) {
        this.distance = distance > 0 ? distance : 0;
        float a = angle % 360;
        this.angle = a < 0 ? a + 360 : a;
        this.blur = blur > 0 ? blur : 0;
        this.color = color & 0xffffff;
        this.opacity = opacity < 0 ? 0 : opacity > 1 ? 1 : opacity;
    }

    /// The horizontal offset of the shadow, in points.
    ///
    /// #### Returns
    ///
    /// the offset, positive to the right
    public float dx() {
        return (float) (distance * Math.cos(Math.toRadians(angle)));
    }

    /// The vertical offset of the shadow, in points.
    ///
    /// #### Returns
    ///
    /// the offset, positive downwards
    public float dy() {
        return (float) (distance * Math.sin(Math.toRadians(angle)));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Shadow)) {
            return false;
        }
        Shadow s = (Shadow) o;
        return Float.floatToIntBits(distance) == Float.floatToIntBits(s.distance)
                && Float.floatToIntBits(angle) == Float.floatToIntBits(s.angle)
                && Float.floatToIntBits(blur) == Float.floatToIntBits(s.blur)
                && color == s.color
                && Float.floatToIntBits(opacity) == Float.floatToIntBits(s.opacity);
    }

    @Override
    public int hashCode() {
        return ((Float.floatToIntBits(distance) * 31 + Float.floatToIntBits(angle)) * 31
                + Float.floatToIntBits(blur)) * 31 + color + Float.floatToIntBits(opacity);
    }

    @Override
    public String toString() {
        return "Shadow[" + distance + " at " + angle + ", blur " + blur + " #"
                + Integer.toHexString(color) + " " + opacity + "]";
    }
}
