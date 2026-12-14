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

/// A square grid on the XZ plane, as three.js `GridHelper`, with the two
/// centre lines in their own colour.
public class GridHelper extends Group {
    /// Creates a 10 by 10 grid of 10 divisions.
    public GridHelper() {
        this(10f, 10);
    }

    /// Creates a grid in grey.
    ///
    /// #### Parameters
    ///
    /// - `size`: the side length
    ///
    /// - `divisions`: cells per side
    public GridHelper(float size, int divisions) {
        this(size, divisions, 0x444444, 0x888888);
    }

    /// Creates a grid.
    ///
    /// #### Parameters
    ///
    /// - `size`: the side length
    ///
    /// - `divisions`: cells per side
    ///
    /// - `colorCenterLine`: colour of the two centre lines
    ///
    /// - `colorGrid`: colour of the other lines
    public GridHelper(float size, int divisions, int colorCenterLine, int colorGrid) {
        int n = Math.max(1, divisions);
        float half = size / 2f;
        float step = size / n;
        boolean centered = n % 2 == 0;
        float[] grid = new float[(n + 1) * 12 - (centered ? 12 : 0)];
        int g = 0;
        for (int i = 0; i <= n; i++) {
            if (centered && i == n / 2) {
                continue;
            }
            float k = -half + i * step;
            g = put(grid, g, -half, k, half, k);
            g = put(grid, g, k, -half, k, half);
        }
        add(new LineSegments(new BufferGeometry().setPositions(grid), new LineBasicMaterial(colorGrid)));
        if (centered) {
            float[] c = new float[12];
            put(c, put(c, 0, -half, 0f, half, 0f), 0f, -half, 0f, half);
            add(new LineSegments(new BufferGeometry().setPositions(c), new LineBasicMaterial(colorCenterLine)));
        }
    }

    private static int put(float[] a, int i, float x0, float z0, float x1, float z1) {
        a[i] = x0;
        a[i + 2] = z0;
        a[i + 3] = x1;
        a[i + 5] = z1;
        return i + 6;
    }
}
