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

import com.codename1.gpu.PrimitiveType;

/// Draws a geometry's vertices as separate segments, one per pair, as
/// three.js `LineSegments`.
public class LineSegments extends MeshNode {
    /// Creates line segments.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the vertices, two per segment
    ///
    /// - `material`: usually a `LineBasicMaterial`
    public LineSegments(BufferGeometry geometry, SceneMaterial material) {
        super(geometry, material);
    }

    @Override
    protected PrimitiveType primitiveType() {
        return PrimitiveType.LINES;
    }

    /// Writes each vertex's distance along the line into the geometry's UVs,
    /// which `LineDashedMaterial` reads, as three.js `computeLineDistances`.
    ///
    /// #### Returns
    ///
    /// this line
    public LineSegments computeLineDistances() {
        float[] p = geometry.getPositions();
        int n = p.length / 3;
        float[] uv = new float[n * 2];
        for (int i = 1; i < n; i++) {
            // each pair starts where the previous pair ended
            if (i % 2 == 0) {
                uv[i * 2] = uv[i * 2 - 2];
                continue;
            }
            float dx = p[i * 3] - p[i * 3 - 3];
            float dy = p[i * 3 + 1] - p[i * 3 - 2];
            float dz = p[i * 3 + 2] - p[i * 3 - 1];
            uv[i * 2] = uv[i * 2 - 2] + (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        geometry.setUvs(uv);
        return this;
    }
}
