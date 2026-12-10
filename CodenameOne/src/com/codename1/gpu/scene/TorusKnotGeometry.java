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

/// A tube wound around a torus `p` times one way and `q` times the other, as
/// three.js `TorusKnotGeometry`.
public class TorusKnotGeometry extends BufferGeometry {
    /// Creates a trefoil knot of radius 1 and tube 0.4.
    public TorusKnotGeometry() {
        this(1f, 0.4f, 64, 8, 2, 3);
    }

    /// Creates a trefoil knot.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the knot radius
    ///
    /// - `tube`: the tube radius
    ///
    /// - `tubularSegments`: segments along the tube
    public TorusKnotGeometry(float radius, float tube, int tubularSegments) {
        this(radius, tube, tubularSegments, 8, 2, 3);
    }

    /// Creates a trefoil knot.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the knot radius
    ///
    /// - `tube`: the tube radius
    ///
    /// - `tubularSegments`: segments along the tube
    ///
    /// - `radialSegments`: segments around the tube
    public TorusKnotGeometry(float radius, float tube, int tubularSegments, int radialSegments) {
        this(radius, tube, tubularSegments, radialSegments, 2, 3);
    }

    /// Creates a torus knot with q = 3.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the knot radius
    ///
    /// - `tube`: the tube radius
    ///
    /// - `tubularSegments`: segments along the tube
    ///
    /// - `radialSegments`: segments around the tube
    ///
    /// - `p`: windings around the axis
    public TorusKnotGeometry(float radius, float tube, int tubularSegments, int radialSegments, int p) {
        this(radius, tube, tubularSegments, radialSegments, p, 3);
    }

    /// Creates the classic trefoil knot (p = 2, q = 3) with 64 by 8 segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the knot's radius
    ///
    /// - `tube`: the tube's radius
    public TorusKnotGeometry(float radius, float tube) {
        this(radius, tube, 64, 8, 2, 3);
    }

    /// Creates a torus knot.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the knot's radius
    ///
    /// - `tube`: the tube's radius
    ///
    /// - `tubularSegments`: segments along the tube
    ///
    /// - `radialSegments`: segments around the tube
    ///
    /// - `p`: windings around the axis of symmetry
    ///
    /// - `q`: windings around the interior circle
    public TorusKnotGeometry(final float radius, final float tube, int tubularSegments,
                             int radialSegments, final int p, final int q) {
        final float[] a = new float[3];
        final float[] b = new float[3];
        fromSurface(Math.max(3, tubularSegments), Math.max(3, radialSegments), new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                double t = u * p * Math.PI * 2;
                curve(t, a);
                curve(t + 0.01, b);
                float tx = b[0] - a[0];
                float ty = b[1] - a[1];
                float tz = b[2] - a[2];
                float nx = b[0] + a[0];
                float ny = b[1] + a[1];
                float nz = b[2] + a[2];
                // binormal = T x N, normal = B x T
                float bx = ty * nz - tz * ny;
                float by = tz * nx - tx * nz;
                float bz = tx * ny - ty * nx;
                nx = by * tz - bz * ty;
                ny = bz * tx - bx * tz;
                nz = bx * ty - by * tx;
                float bl = len(bx, by, bz);
                float nl = len(nx, ny, nz);
                double ang = v * Math.PI * 2;
                float cx = (float) -Math.cos(ang);
                float cy = (float) Math.sin(ang);
                float dx = (cx * nx / nl + cy * bx / bl);
                float dy = (cx * ny / nl + cy * by / bl);
                float dz = (cx * nz / nl + cy * bz / bl);
                out[0] = a[0] + tube * dx;
                out[1] = a[1] + tube * dy;
                out[2] = a[2] + tube * dz;
                out[3] = dx;
                out[4] = dy;
                out[5] = dz;
            }

            private void curve(double t, float[] o) {
                double qp = (double) q / p * t;
                double cs = Math.cos(qp);
                o[0] = (float) (radius * (2 + cs) * 0.5 * Math.cos(t));
                o[1] = (float) (radius * (2 + cs) * 0.5 * Math.sin(t));
                o[2] = (float) (radius * Math.sin(qp) * 0.5);
            }
        });
    }

    private static float len(float x, float y, float z) {
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        return l == 0f ? 1f : l;
    }
}
