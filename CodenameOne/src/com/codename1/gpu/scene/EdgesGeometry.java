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

import java.util.HashMap;
import java.util.Map;

/// The outline edges of a geometry, as three.js `EdgesGeometry`: an edge is
/// kept where its two triangles meet at more than `thresholdAngle` degrees, or
/// where it borders only one triangle. A box gives its twelve edges, not the
/// diagonals of its faces. Draw it with `LineSegments`.
public class EdgesGeometry extends BufferGeometry {
    /// Builds the edges with the default 1 degree threshold.
    ///
    /// #### Parameters
    ///
    /// - `source`: a triangle geometry
    public EdgesGeometry(BufferGeometry source) {
        this(source, 1f);
    }

    /// Builds the edges.
    ///
    /// #### Parameters
    ///
    /// - `source`: a triangle geometry
    ///
    /// - `thresholdAngle`: the crease angle, degrees
    public EdgesGeometry(BufferGeometry source, float thresholdAngle) {
        float[] p = source.getPositions();
        int[] idx = source.getIndex();
        int tris = (idx != null ? idx.length : source.getVertexCount()) / 3;
        int vc = source.getVertexCount();
        // weld vertices at the same position, so split normals do not split edges
        int[] weld = weld(p, vc);
        float cosThreshold = (float) Math.cos(Math.toRadians(thresholdAngle));
                float[] firstNormal = new float[tris * 9];
        int[] firstVertex = new int[tris * 6];
        boolean[] keep = new boolean[tris * 3];
        boolean[] shared = new boolean[tris * 3];
        int n = 0;
        Map<Long, Integer> seen = new HashMap<Long, Integer>();
        float[] fn = new float[3];
        for (int t = 0; t < tris; t++) {
            int i0 = WireframeGeometry.vertex(idx, t * 3);
            int i1 = WireframeGeometry.vertex(idx, t * 3 + 1);
            int i2 = WireframeGeometry.vertex(idx, t * 3 + 2);
            if (!faceNormal(p, i0, i1, i2, fn)) {
                continue;
            }
            int[] tri = {i0, i1, i2};
            for (int e = 0; e < 3; e++) {
                int a = tri[e];
                int b = tri[(e + 1) % 3];
                int wa = weld[a];
                int wb = weld[b];
                long key = ((long) Math.min(wa, wb) << 32) | Math.max(wa, wb);
                Integer prev = seen.get(key);
                if (prev == null) {
                    seen.put(key, n);
                    System.arraycopy(fn, 0, firstNormal, n * 3, 3);
                    firstVertex[n * 2] = a;
                    firstVertex[n * 2 + 1] = b;
                    n++;
                } else {
                    int k = prev;
                    shared[k] = true;
                    float d = fn[0] * firstNormal[k * 3] + fn[1] * firstNormal[k * 3 + 1]
                            + fn[2] * firstNormal[k * 3 + 2];
                    if (d <= cosThreshold) {
                        keep[k] = true;
                    }
                }
            }
        }
        WireframeGeometry.EdgeSet edges = new WireframeGeometry.EdgeSet(n);
        for (int k = 0; k < n; k++) {
            if (keep[k] || !shared[k]) {
                edges.add(firstVertex[k * 2], firstVertex[k * 2 + 1]);
            }
        }
        setPositions(edges.positions(p));
        setPrimitiveType(PrimitiveType.LINES);
    }

    private static boolean faceNormal(float[] p, int a, int b, int c, float[] out) {
        float ux = p[b * 3] - p[a * 3];
        float uy = p[b * 3 + 1] - p[a * 3 + 1];
        float uz = p[b * 3 + 2] - p[a * 3 + 2];
        float vx = p[c * 3] - p[a * 3];
        float vy = p[c * 3 + 1] - p[a * 3 + 1];
        float vz = p[c * 3 + 2] - p[a * 3 + 2];
        float nx = uy * vz - uz * vy;
        float ny = uz * vx - ux * vz;
        float nz = ux * vy - uy * vx;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l == 0f) {
            return false;
        }
        out[0] = nx / l;
        out[1] = ny / l;
        out[2] = nz / l;
        return true;
    }

    private static int[] weld(float[] p, int vc) {
        int[] out = new int[vc];
        Map<String, Integer> map = new HashMap<String, Integer>();
        for (int i = 0; i < vc; i++) {
            String key = Math.round(p[i * 3] * 1e4f) + "," + Math.round(p[i * 3 + 1] * 1e4f) + ","
                    + Math.round(p[i * 3 + 2] * 1e4f);
            Integer w = map.get(key);
            if (w == null) {
                map.put(key, i);
                out[i] = i;
            } else {
                out[i] = w;
            }
        }
        return out;
    }
}
