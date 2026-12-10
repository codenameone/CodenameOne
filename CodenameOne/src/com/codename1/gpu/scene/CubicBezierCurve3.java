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

/// A cubic Bezier curve, as three.js `CubicBezierCurve3`.
public class CubicBezierCurve3 extends Curve {
    /// The start.
    public final Vector3 v0 = new Vector3();
    /// The first control point.
    public final Vector3 v1 = new Vector3();
    /// The second control point.
    public final Vector3 v2 = new Vector3();
    /// The end.
    public final Vector3 v3 = new Vector3();

    /// Creates a curve.
    ///
    /// #### Parameters
    ///
    /// - `v0`: the start
    ///
    /// - `v1`: the first control point
    ///
    /// - `v2`: the second control point
    ///
    /// - `v3`: the end
    public CubicBezierCurve3(Vector3 v0, Vector3 v1, Vector3 v2, Vector3 v3) {
        this.v0.copyFrom(v0);
        this.v1.copyFrom(v1);
        this.v2.copyFrom(v2);
        this.v3.copyFrom(v3);
    }

    @Override
    public Vector3 getPoint(float t, Vector3 target) {
        float k = 1f - t;
        float a = k * k * k;
        float b = 3f * k * k * t;
        float c = 3f * k * t * t;
        float d = t * t * t;
        return target.set(a * v0.x + b * v1.x + c * v2.x + d * v3.x,
                a * v0.y + b * v1.y + c * v2.y + d * v3.y,
                a * v0.z + b * v1.z + c * v2.z + d * v3.z);
    }
}
