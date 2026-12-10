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

/// A flat annulus in the XY plane facing +Z, as three.js `RingGeometry`.
public class RingGeometry extends BufferGeometry {
    /// Creates a ring from 0.5 to 1.
    public RingGeometry() {
        this(0.5f, 1f, 32);
    }

    /// Creates a ring with 32 segments.
    ///
    /// #### Parameters
    ///
    /// - `innerRadius`: the hole's radius
    ///
    /// - `outerRadius`: the outer radius
    public RingGeometry(float innerRadius, float outerRadius) {
        this(innerRadius, outerRadius, 32);
    }

    /// Creates a ring.
    ///
    /// #### Parameters
    ///
    /// - `innerRadius`: the hole's radius
    ///
    /// - `outerRadius`: the outer radius
    ///
    /// - `thetaSegments`: segments around, at least 3
    public RingGeometry(final float innerRadius, final float outerRadius, int thetaSegments) {
        fromSurface(Math.max(3, thetaSegments), 1, new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                double a = u * Math.PI * 2;
                float r = innerRadius + (outerRadius - innerRadius) * v;
                out[0] = (float) Math.cos(a) * r;
                out[1] = (float) Math.sin(a) * r;
                out[2] = 0f;
                out[3] = 0f;
                out[4] = 0f;
                out[5] = 1f;
            }
        });
    }
}
