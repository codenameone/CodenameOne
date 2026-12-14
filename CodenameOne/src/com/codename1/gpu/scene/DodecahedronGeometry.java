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

/// A twelve sided solid of pentagons, as three.js `DodecahedronGeometry`. It
/// is built as the dual of the icosahedron: one vertex per icosahedron face,
/// one pentagon per icosahedron vertex.
public class DodecahedronGeometry extends PolyhedronGeometry {
    /// Creates a unit dodecahedron.
    public DodecahedronGeometry() {
        this(1f, 0);
    }

    /// Creates a dodecahedron with no subdivision.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public DodecahedronGeometry(float radius) {
        this(radius, 0);
    }

    /// Creates a dodecahedron.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `detail`: subdivision level
    public DodecahedronGeometry(float radius, int detail) {
        super(dualVertices(), dualIndices(), radius, detail);
    }

    private static float[] dualVertices() {
        int[] f = IcosahedronGeometry.INDICES;
        float[] v = IcosahedronGeometry.VERTICES;
        float[] out = new float[f.length];
        for (int t = 0; t < f.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                out[t + k] = (v[f[t] * 3 + k] + v[f[t + 1] * 3 + k] + v[f[t + 2] * 3 + k]) / 3f;
            }
        }
        return out;
    }

    private static int[] dualIndices() {
        int[] f = IcosahedronGeometry.INDICES;
        float[] v = IcosahedronGeometry.VERTICES;
        float[] centers = dualVertices();
        int[] out = new int[12 * 3 * 3];
        int o = 0;
        for (int vi = 0; vi < 12; vi++) {
            int[] ring = new int[5];
            int rc = 0;
            for (int t = 0; t < f.length / 3 && rc < 5; t++) {
                if (f[t * 3] == vi || f[t * 3 + 1] == vi || f[t * 3 + 2] == vi) {
                    ring[rc++] = t;
                }
            }
            // order the five face centres by angle around the vertex axis
            float ax = v[vi * 3];
            float ay = v[vi * 3 + 1];
            float az = v[vi * 3 + 2];
            float[] ref = sub(centers, ring[0], ax, ay, az);
            float[] side = crossv(ax, ay, az, ref);
            double[] ang = new double[5];
            for (int i = 0; i < 5; i++) {
                float[] d = sub(centers, ring[i], ax, ay, az);
                ang[i] = MathUtil.atan2(dot(d, side), dot(d, ref));
            }
            for (int i = 1; i < 5; i++) {
                for (int j = i; j > 0 && ang[j] < ang[j - 1]; j--) {
                    double ta = ang[j];
                    ang[j] = ang[j - 1];
                    ang[j - 1] = ta;
                    int tr = ring[j];
                    ring[j] = ring[j - 1];
                    ring[j - 1] = tr;
                }
            }
            for (int i = 1; i < 4; i++) {
                out[o++] = ring[0];
                out[o++] = ring[i];
                out[o++] = ring[i + 1];
            }
        }
        return out;
    }

    private static float[] sub(float[] c, int i, float x, float y, float z) {
        return new float[]{c[i * 3] - x, c[i * 3 + 1] - y, c[i * 3 + 2] - z};
    }

    private static float[] crossv(float x, float y, float z, float[] b) {
        return new float[]{y * b[2] - z * b[1], z * b[0] - x * b[2], x * b[1] - y * b[0]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
