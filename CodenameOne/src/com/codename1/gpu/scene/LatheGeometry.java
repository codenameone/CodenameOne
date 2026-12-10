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

/// A surface of revolution: a profile in the XY plane (x is the radius) swept
/// around Y, as three.js `LatheGeometry`. Vases, bottles and chess pieces.
public class LatheGeometry extends BufferGeometry {
    /// Creates a full revolution with 12 segments.
    ///
    /// #### Parameters
    ///
    /// - `profile`: x, y pairs from bottom to top
    public LatheGeometry(float[] profile) {
        this(profile, 12);
    }

    /// Creates a full revolution.
    ///
    /// #### Parameters
    ///
    /// - `profile`: x, y pairs, at least two points
    ///
    /// - `segments`: segments around, at least 3
    public LatheGeometry(final float[] profile, int segments) {
        final int pts = profile.length / 2;
        if (pts < 2) {
            throw new IllegalArgumentException("a lathe profile needs at least two points");
        }
        fromSurface(Math.max(3, segments), pts - 1, new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                int i = Math.round(v * (pts - 1));
                float r = profile[i * 2];
                float y = profile[i * 2 + 1];
                // profile tangent by central difference; normal is it turned
                int i0 = Math.max(0, i - 1);
                int i1 = Math.min(pts - 1, i + 1);
                float dr = profile[i1 * 2] - profile[i0 * 2];
                float dy = profile[i1 * 2 + 1] - profile[i0 * 2 + 1];
                float nr = dy;
                float ny = -dr;
                float l = (float) Math.sqrt(nr * nr + ny * ny);
                if (l == 0f) {
                    l = 1f;
                }
                double phi = u * Math.PI * 2;
                float s = (float) Math.sin(phi);
                float c = (float) Math.cos(phi);
                out[0] = r * s;
                out[1] = y;
                out[2] = r * c;
                out[3] = nr / l * s;
                out[4] = ny / l;
                out[5] = nr / l * c;
            }
        });
    }
}
