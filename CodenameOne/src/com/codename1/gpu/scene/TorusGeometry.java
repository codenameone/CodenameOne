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

/// A torus in the XY plane, as three.js `TorusGeometry`.
public class TorusGeometry extends BufferGeometry {
    /// Creates a torus of radius 1 and tube 0.4.
    public TorusGeometry() {
        this(1f, 0.4f, 12, 48);
    }

    /// Creates a torus with 48 tubular segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: from the centre to the middle of the tube
    ///
    /// - `tube`: the tube radius
    ///
    /// - `radialSegments`: segments around the tube
    public TorusGeometry(float radius, float tube, int radialSegments) {
        this(radius, tube, radialSegments, 48);
    }

    /// Creates a torus with 12 by 48 segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: from the centre to the middle of the tube
    ///
    /// - `tube`: the tube's radius
    public TorusGeometry(float radius, float tube) {
        this(radius, tube, 12, 48);
    }

    /// Creates a torus.
    ///
    /// #### Parameters
    ///
    /// - `radius`: from the centre to the middle of the tube
    ///
    /// - `tube`: the tube's radius
    ///
    /// - `radialSegments`: segments around the tube, at least 3
    ///
    /// - `tubularSegments`: segments around the ring, at least 3
    public TorusGeometry(final float radius, final float tube, int radialSegments, int tubularSegments) {
        this(radius, tube, radialSegments, tubularSegments, (float) (Math.PI * 2));
    }

    /// Creates a torus, or the part of one spanning `arc` around the ring, as
    /// three.js.
    ///
    /// #### Parameters
    ///
    /// - `radius`: from the centre to the middle of the tube
    ///
    /// - `tube`: the tube's radius
    ///
    /// - `radialSegments`: segments around the tube, at least 3
    ///
    /// - `tubularSegments`: segments around the ring, at least 3
    ///
    /// - `arc`: the angle around the ring in radians; 2 PI closes it
    public TorusGeometry(final float radius, final float tube, int radialSegments, int tubularSegments,
                         final float arc) {
        fromSurface(Math.max(3, tubularSegments), Math.max(3, radialSegments), (u, v, out) -> {
            double phi = (double) u * arc;
            double psi = v * Math.PI * 2;
            float cp = (float) Math.cos(phi);
            float sp = (float) Math.sin(phi);
            float cs = (float) Math.cos(psi);
            float ss = (float) Math.sin(psi);
            out[0] = (radius + tube * cs) * cp;
            out[1] = (radius + tube * cs) * sp;
            out[2] = tube * ss;
            out[3] = cs * cp;
            out[4] = cs * sp;
            out[5] = ss;
        });
    }
}
