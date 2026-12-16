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

/// A 4D vector, as three.js `Vector4`: homogeneous points and packed values.
/// Methods change this vector and return it, so calls chain.
public class Vector4 {
    /// The x component.
    public float x;
    /// The y component.
    public float y;
    /// The z component.
    public float z;
    /// The w component.
    public float w = 1f;

    /// Creates (0, 0, 0, 1).
    public Vector4() {
    }

    /// Creates a vector.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// - `z`: z
    ///
    /// - `w`: w
    public Vector4(float x, float y, float z, float w) {
        set(x, y, z, w);
    }

    /// Sets every component.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// - `z`: z
    ///
    /// - `w`: w
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector4 set(float x, float y, float z, float w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
        return this;
    }

    /// Copies another vector into this one.
    ///
    /// #### Parameters
    ///
    /// - `v`: the source
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector4 copyFrom(Vector4 v) {
        return set(v.x, v.y, v.z, v.w);
    }

    /// Returns a new vector with the same components.
    ///
    /// #### Returns
    ///
    /// the copy
    public Vector4 copy() {
        return new Vector4(x, y, z, w);
    }

    /// Adds another vector.
    ///
    /// #### Parameters
    ///
    /// - `v`: the vector to add
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector4 add(Vector4 v) {
        return set(x + v.x, y + v.y, z + v.z, w + v.w);
    }

    /// Multiplies every component.
    ///
    /// #### Parameters
    ///
    /// - `s`: the factor
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector4 multiplyScalar(float s) {
        return set(x * s, y * s, z * s, w * s);
    }

    /// Returns the dot product.
    ///
    /// #### Parameters
    ///
    /// - `v`: the other vector
    ///
    /// #### Returns
    ///
    /// the dot product
    public float dot(Vector4 v) {
        return x * v.x + y * v.y + z * v.z + w * v.w;
    }

    /// Returns the length.
    ///
    /// #### Returns
    ///
    /// the length
    public float length() {
        return (float) Math.sqrt(dot(this));
    }

    /// Transforms by a column-major 4x4 matrix.
    ///
    /// #### Parameters
    ///
    /// - `m`: the matrix, 16 floats
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector4 applyMatrix4(float[] m) {
        return set(m[0] * x + m[4] * y + m[8] * z + m[12] * w,
                m[1] * x + m[5] * y + m[9] * z + m[13] * w,
                m[2] * x + m[6] * y + m[10] * z + m[14] * w,
                m[3] * x + m[7] * y + m[11] * z + m[15] * w);
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ", " + w + ")";
    }
}
