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

/// A UV sphere centred on the origin, as three.js `SphereGeometry`.
public class SphereGeometry extends BufferGeometry {
    /// Creates a unit sphere with 32 by 16 segments.
    public SphereGeometry() {
        this(1f, 32, 16);
    }

    /// Creates a sphere.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public SphereGeometry(float radius) {
        this(radius, 32, 16);
    }

    /// Creates a sphere with 16 height segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `widthSegments`: segments around
    public SphereGeometry(float radius, int widthSegments) {
        this(radius, widthSegments, 16);
    }

    /// Creates a sphere.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `widthSegments`: segments around the equator, at least 3
    ///
    /// - `heightSegments`: segments pole to pole, at least 2
    public SphereGeometry(float radius, int widthSegments, int heightSegments) {
        this(radius, widthSegments, heightSegments, 0f, (float) (Math.PI * 2), 0f, (float) Math.PI);
    }

    /// Creates a sphere or a slice of one.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `widthSegments`: segments around, at least 3
    ///
    /// - `heightSegments`: segments top to bottom, at least 2
    ///
    /// - `phiStart`: start angle around Y
    ///
    /// - `phiLength`: sweep around Y
    ///
    /// - `thetaStart`: start angle from the top pole
    ///
    /// - `thetaLength`: sweep from the top pole
    public SphereGeometry(final float radius, int widthSegments, int heightSegments,
                          final float phiStart, final float phiLength,
                          final float thetaStart, final float thetaLength) {
        fromSurface(Math.max(3, widthSegments), Math.max(2, heightSegments), new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                double phi = phiStart + u * phiLength;
                double theta = thetaStart + v * thetaLength;
                float nx = (float) (Math.sin(theta) * Math.sin(phi));
                float ny = (float) Math.cos(theta);
                float nz = (float) (Math.sin(theta) * Math.cos(phi));
                out[0] = nx * radius;
                out[1] = ny * radius;
                out[2] = nz * radius;
                out[3] = nx;
                out[4] = ny;
                out[5] = nz;
            }
        });
    }
}
