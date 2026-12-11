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

/// A cylinder, or a truncated cone, along Y centred on the origin, as three.js
/// `CylinderGeometry`.
public class CylinderGeometry extends BufferGeometry {
    /// Creates a unit cylinder.
    public CylinderGeometry() {
        this(1f, 1f, 1f, 32, 1, false);
    }

    /// Creates a capped cylinder with 32 radial segments.
    ///
    /// #### Parameters
    ///
    /// - `radiusTop`: radius at y = height / 2
    ///
    /// - `radiusBottom`: radius at y = -height / 2
    ///
    /// - `height`: the height
    public CylinderGeometry(float radiusTop, float radiusBottom, float height) {
        this(radiusTop, radiusBottom, height, 32, 1, false);
    }

    /// Creates a capped cylinder.
    ///
    /// #### Parameters
    ///
    /// - `radiusTop`: radius at the top
    ///
    /// - `radiusBottom`: radius at the bottom
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around
    public CylinderGeometry(float radiusTop, float radiusBottom, float height, int radialSegments) {
        this(radiusTop, radiusBottom, height, radialSegments, 1, false);
    }

    /// Creates a capped cylinder.
    ///
    /// #### Parameters
    ///
    /// - `radiusTop`: radius at the top
    ///
    /// - `radiusBottom`: radius at the bottom
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around
    ///
    /// - `heightSegments`: segments along Y
    public CylinderGeometry(float radiusTop, float radiusBottom, float height, int radialSegments, int heightSegments) {
        this(radiusTop, radiusBottom, height, radialSegments, heightSegments, false);
    }

    /// Creates a cylinder.
    ///
    /// #### Parameters
    ///
    /// - `radiusTop`: radius at y = height / 2
    ///
    /// - `radiusBottom`: radius at y = -height / 2
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around, at least 3
    ///
    /// - `heightSegments`: segments along Y
    ///
    /// - `openEnded`: true to leave out the caps
    public CylinderGeometry(final float radiusTop, final float radiusBottom, final float height,
                            int radialSegments, int heightSegments, boolean openEnded) {
        this(radiusTop, radiusBottom, height, radialSegments, heightSegments, openEnded, 0f, (float) (Math.PI * 2));
    }

    /// Creates a cylinder, or the part of one from `thetaStart` through
    /// `thetaLength` around Y, as three.js.
    ///
    /// #### Parameters
    ///
    /// - `radiusTop`: radius at y = height / 2
    ///
    /// - `radiusBottom`: radius at y = -height / 2
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around, at least 3
    ///
    /// - `heightSegments`: segments along Y
    ///
    /// - `openEnded`: true to leave out the caps
    ///
    /// - `thetaStart`: the start angle in radians; 0 is +Z, as in three.js
    ///
    /// - `thetaLength`: the angle the surface spans; 2 PI is a whole cylinder
    public CylinderGeometry(final float radiusTop, final float radiusBottom, final float height,
                            int radialSegments, int heightSegments, boolean openEnded,
                            final float thetaStart, final float thetaLength) {
        final int rs = Math.max(3, radialSegments);
        final float slope = (radiusBottom - radiusTop) / height;
        final float nl = (float) Math.sqrt(1 + slope * slope);
        fromSurface(rs, Math.max(1, heightSegments), (u, v, out) -> {
            double phi = thetaStart + (double) u * thetaLength;
            float s = (float) Math.sin(phi);
            float c = (float) Math.cos(phi);
            float r = radiusTop + (radiusBottom - radiusTop) * v;
            out[0] = r * s;
            out[1] = height / 2f - v * height;
            out[2] = r * c;
            out[3] = s / nl;
            out[4] = slope / nl;
            out[5] = c / nl;
        });
        if (!openEnded) {
            if (radiusTop > 0f) {
                // The top cap maps disc angle a to cylinder angle a + PI / 2.
                merge(new CircleGeometry(radiusTop, rs, thetaStart - (float) (Math.PI / 2), thetaLength)
                        .cap(height / 2f, true));
            }
            if (radiusBottom > 0f) {
                // The bottom cap maps disc angle a to cylinder angle PI / 2 - a.
                merge(new CircleGeometry(radiusBottom, rs,
                        (float) (Math.PI / 2) - thetaStart - thetaLength, thetaLength).cap(-height / 2f, false));
            }
        }
    }
}
