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

/// A mutable 3D vector, shaped like three.js `Vector3`. Every mutator returns
/// `this` so calls chain the way they do in JavaScript. `clone()` is spelled
/// `copy()` here: device code must never rely on `Object.clone()`.
public final class Vector3 {
    /// The x component.
    public float x;
    /// The y component.
    public float y;
    /// The z component.
    public float z;

    /// Creates the zero vector.
    public Vector3() {
    }

    /// Creates a vector from its components.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x component
    ///
    /// - `y`: the y component
    ///
    /// - `z`: the z component
    public Vector3(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /// Sets every component.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x component
    ///
    /// - `y`: the y component
    ///
    /// - `z`: the z component
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 set(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    /// Sets all three components to one value.
    ///
    /// #### Parameters
    ///
    /// - `s`: the value
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 setScalar(float s) {
        return set(s, s, s);
    }

    /// Copies another vector into this one (three.js `copy(v)`).
    ///
    /// #### Parameters
    ///
    /// - `v`: the source
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 copyFrom(Vector3 v) {
        return set(v.x, v.y, v.z);
    }

    /// Returns a new vector equal to this one (three.js `clone()`).
    ///
    /// #### Returns
    ///
    /// a new vector
    public Vector3 copy() {
        return new Vector3(x, y, z);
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
    public Vector3 add(Vector3 v) {
        return set(x + v.x, y + v.y, z + v.z);
    }

    /// Subtracts another vector.
    ///
    /// #### Parameters
    ///
    /// - `v`: the vector to subtract
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 sub(Vector3 v) {
        return set(x - v.x, y - v.y, z - v.z);
    }

    /// Multiplies every component by a scalar.
    ///
    /// #### Parameters
    ///
    /// - `s`: the scalar
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 multiplyScalar(float s) {
        return set(x * s, y * s, z * s);
    }

    /// The dot product with another vector.
    ///
    /// #### Parameters
    ///
    /// - `v`: the other vector
    ///
    /// #### Returns
    ///
    /// the dot product
    public float dot(Vector3 v) {
        return x * v.x + y * v.y + z * v.z;
    }

    /// Sets this vector to the cross product of itself and another.
    ///
    /// #### Parameters
    ///
    /// - `v`: the right hand operand
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 cross(Vector3 v) {
        return set(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x);
    }

    /// The Euclidean length.
    ///
    /// #### Returns
    ///
    /// the length
    public float length() {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    /// The distance to another point.
    ///
    /// #### Parameters
    ///
    /// - `v`: the other point
    ///
    /// #### Returns
    ///
    /// the distance
    public float distanceTo(Vector3 v) {
        float dx = x - v.x;
        float dy = y - v.y;
        float dz = z - v.z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /// Scales this vector to length 1; the zero vector is left as it is.
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 normalize() {
        float l = length();
        return l > 0f ? multiplyScalar(1f / l) : this;
    }

    /// Moves this vector toward another by a fraction.
    ///
    /// #### Parameters
    ///
    /// - `v`: the target
    ///
    /// - `alpha`: 0 keeps this vector, 1 lands on `v`
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 lerp(Vector3 v, float alpha) {
        return set(x + (v.x - x) * alpha, y + (v.y - y) * alpha, z + (v.z - z) * alpha);
    }

    /// Transforms this vector as a point by a column-major 4x4 matrix,
    /// including the perspective divide.
    ///
    /// #### Parameters
    ///
    /// - `m`: the 16 element matrix
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 applyMatrix4(float[] m) {
        float px = x;
        float py = y;
        float pz = z;
        float w = m[3] * px + m[7] * py + m[11] * pz + m[15];
        if (w == 0f) {
            w = 1f;
        }
        return set((m[0] * px + m[4] * py + m[8] * pz + m[12]) / w,
                (m[1] * px + m[5] * py + m[9] * pz + m[13]) / w,
                (m[2] * px + m[6] * py + m[10] * pz + m[14]) / w);
    }

    /// Rotates this vector as a direction by a column-major 4x4 matrix,
    /// ignoring translation.
    ///
    /// #### Parameters
    ///
    /// - `m`: the 16 element matrix
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector3 transformDirection(float[] m) {
        float px = x;
        float py = y;
        float pz = z;
        set(m[0] * px + m[4] * py + m[8] * pz,
                m[1] * px + m[5] * py + m[9] * pz,
                m[2] * px + m[6] * py + m[10] * pz);
        return normalize();
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }
}
