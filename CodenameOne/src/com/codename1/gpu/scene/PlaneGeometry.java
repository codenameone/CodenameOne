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

/// A flat rectangle in the XY plane facing +Z, as three.js `PlaneGeometry`.
/// Rotate it by `-PI / 2` about X for a floor.
public class PlaneGeometry extends BufferGeometry {
    /// Creates a 1 by 1 plane.
    public PlaneGeometry() {
        this(1f, 1f, 1, 1);
    }

    /// Creates a plane of one cell.
    ///
    /// #### Parameters
    ///
    /// - `width`: size along x
    ///
    /// - `height`: size along y
    public PlaneGeometry(float width, float height) {
        this(width, height, 1, 1);
    }

    /// Creates a subdivided plane.
    ///
    /// #### Parameters
    ///
    /// - `width`: size along x
    ///
    /// - `height`: size along y
    ///
    /// - `widthSegments`: cells along x
    ///
    /// - `heightSegments`: cells along y
    public PlaneGeometry(final float width, final float height, int widthSegments, int heightSegments) {
        fromSurface(Math.max(1, widthSegments), Math.max(1, heightSegments), new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                out[0] = (u - 0.5f) * width;
                out[1] = (0.5f - v) * height;
                out[2] = 0f;
                out[3] = 0f;
                out[4] = 0f;
                out[5] = 1f;
            }
        });
        flipV(this);
    }

    /// Texture coordinates in three.js run v upward; `fromSurface` runs them
    /// down the surface, so planes and boxes flip them back.
    static void flipV(BufferGeometry g) {
        float[] t = g.getUvs();
        for (int i = 1; i < t.length; i += 2) {
            t[i] = 1f - t[i];
        }
    }
}
