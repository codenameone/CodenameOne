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

import com.codename1.util.MathUtil;

/// A convex polyhedron projected onto a sphere, optionally subdivided, as
/// three.js `PolyhedronGeometry`. Faces are flat shaded: every triangle has
/// its own vertices.
public class PolyhedronGeometry extends BufferGeometry {
    /// Creates a polyhedron.
    ///
    /// #### Parameters
    ///
    /// - `vertices`: x, y, z triples of the base solid
    ///
    /// - `indices`: triangles of the base solid
    ///
    /// - `radius`: the radius of the circumscribed sphere
    ///
    /// - `detail`: subdivisions per edge minus one; 0 keeps the base faces
    public PolyhedronGeometry(float[] vertices, int[] indices, float radius, int detail) {
        int div = Math.max(0, detail) + 1;
        int triCount = indices.length / 3 * div * div;
        float[] p = new float[triCount * 9];
        int[] o = {0};
        for (int t = 0; t < indices.length; t += 3) {
            subdivide(vertices, indices[t], indices[t + 1], indices[t + 2], div, radius, p, o);
        }
        float[] n = new float[p.length];
        float[] uv = new float[p.length / 3 * 2];
        int[] idx = new int[p.length / 3];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
            float x = p[i * 3];
            float y = p[i * 3 + 1];
            float z = p[i * 3 + 2];
            uv[i * 2] = (float) (MathUtil.atan2(x, z) / (Math.PI * 2) + 0.5);
            uv[i * 2 + 1] = (float) (MathUtil.asin(Math.max(-1f, Math.min(1f, y / radius))) / Math.PI + 0.5);
        }
        // Outward test per triangle, using the centroid as the normal.
        for (int t = 0; t < idx.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                n[(t + k) * 3] = p[t * 3] + p[(t + 1) * 3] + p[(t + 2) * 3];
                n[(t + k) * 3 + 1] = p[t * 3 + 1] + p[(t + 1) * 3 + 1] + p[(t + 2) * 3 + 1];
                n[(t + k) * 3 + 2] = p[t * 3 + 2] + p[(t + 1) * 3 + 2] + p[(t + 2) * 3 + 2];
            }
            int[] one = {t, t + 1, t + 2};
            orientOutward(p, n, one);
            idx[t + 1] = one[1];
            idx[t + 2] = one[2];
        }
        setPositions(p);
        setUvs(uv);
        setIndex(idx);
        computeVertexNormals();
        // computeVertexNormals averages only within a triangle here, since no
        // vertex is shared, so the result is flat shading.
    }

    private static void subdivide(float[] v, int ia, int ib, int ic, int div, float radius,
                                  float[] out, int[] o) {
        float[] a = {v[ia * 3], v[ia * 3 + 1], v[ia * 3 + 2]};
        float[] b = {v[ib * 3], v[ib * 3 + 1], v[ib * 3 + 2]};
        float[] c = {v[ic * 3], v[ic * 3 + 1], v[ic * 3 + 2]};
        for (int i = 0; i < div; i++) {
            for (int j = 0; j < div - i; j++) {
                emit(a, b, c, i, j, div, radius, out, o);
                emit(a, b, c, i + 1, j, div, radius, out, o);
                emit(a, b, c, i, j + 1, div, radius, out, o);
                if (j < div - i - 1) {
                    emit(a, b, c, i + 1, j, div, radius, out, o);
                    emit(a, b, c, i + 1, j + 1, div, radius, out, o);
                    emit(a, b, c, i, j + 1, div, radius, out, o);
                }
            }
        }
    }

    private static void emit(float[] a, float[] b, float[] c, int i, int j, int div, float radius,
                             float[] out, int[] o) {
        float fi = (float) i / div;
        float fj = (float) j / div;
        float fa = 1f - fi - fj;
        float x = a[0] * fa + b[0] * fi + c[0] * fj;
        float y = a[1] * fa + b[1] * fi + c[1] * fj;
        float z = a[2] * fa + b[2] * fi + c[2] * fj;
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        out[o[0]++] = x / l * radius;
        out[o[0]++] = y / l * radius;
        out[o[0]++] = z / l * radius;
    }
}
