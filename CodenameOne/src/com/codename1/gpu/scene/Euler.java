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

/// Rotation angles in radians applied in X, then Y, then Z order, shaped like
/// three.js `Euler` with its default `'XYZ'` order.
public final class Euler {
    /// Rotation about the x axis, in radians.
    public float x;
    /// Rotation about the y axis, in radians.
    public float y;
    /// Rotation about the z axis, in radians.
    public float z;

    /// Sets every angle.
    ///
    /// #### Parameters
    ///
    /// - `x`: radians about x
    ///
    /// - `y`: radians about y
    ///
    /// - `z`: radians about z
    ///
    /// #### Returns
    ///
    /// this rotation
    public Euler set(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    /// Writes the equivalent unit quaternion `{x, y, z, w}`.
    ///
    /// #### Parameters
    ///
    /// - `q`: a four element array to fill
    public void toQuaternion(float[] q) {
        double c1 = Math.cos(x / 2.0);
        double c2 = Math.cos(y / 2.0);
        double c3 = Math.cos(z / 2.0);
        double s1 = Math.sin(x / 2.0);
        double s2 = Math.sin(y / 2.0);
        double s3 = Math.sin(z / 2.0);
        q[0] = (float) (s1 * c2 * c3 + c1 * s2 * s3);
        q[1] = (float) (c1 * s2 * c3 - s1 * c2 * s3);
        q[2] = (float) (c1 * c2 * s3 + s1 * s2 * c3);
        q[3] = (float) (c1 * c2 * c3 - s1 * s2 * s3);
    }

    /// Sets these angles (XYZ order) from a unit quaternion `{x, y, z, w}`,
    /// as three.js `setFromQuaternion`.
    ///
    /// #### Parameters
    ///
    /// - `q`: the quaternion
    ///
    /// #### Returns
    ///
    /// this euler
    public Euler setFromQuaternion(float[] q) {
        double qx = q[0];
        double qy = q[1];
        double qz = q[2];
        double qw = q[3];
        double m11 = 1 - 2 * (qy * qy + qz * qz);
        double m12 = 2 * (qx * qy - qz * qw);
        double m13 = 2 * (qx * qz + qy * qw);
        double m22 = 1 - 2 * (qx * qx + qz * qz);
        double m23 = 2 * (qy * qz - qx * qw);
        double m32 = 2 * (qy * qz + qx * qw);
        double m33 = 1 - 2 * (qx * qx + qy * qy);
        y = (float) MathUtil.asin(Math.max(-1.0, Math.min(1.0, m13)));
        if (Math.abs(m13) < 0.9999999) {
            x = (float) MathUtil.atan2(-m23, m33);
            z = (float) MathUtil.atan2(-m12, m11);
        } else {
            x = (float) MathUtil.atan2(m32, m22);
            z = 0f;
        }
        return this;
    }
}
