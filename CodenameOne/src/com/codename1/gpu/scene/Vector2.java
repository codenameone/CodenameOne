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

/// A 2D vector, as three.js `Vector2`: texture coordinates, pointer positions
/// and shape points. Methods change this vector and return it, so calls chain.
public class Vector2 {
    /// The x component.
    public float x;
    /// The y component.
    public float y;

    /// Creates (0, 0).
    public Vector2() {
    }

    /// Creates a vector.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    public Vector2(float x, float y) {
        this.x = x;
        this.y = y;
    }

    /// Sets both components.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector2 set(float x, float y) {
        this.x = x;
        this.y = y;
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
    public Vector2 copyFrom(Vector2 v) {
        return set(v.x, v.y);
    }

    /// Returns a new vector with the same components.
    ///
    /// #### Returns
    ///
    /// the copy
    public Vector2 copy() {
        return new Vector2(x, y);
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
    public Vector2 add(Vector2 v) {
        return set(x + v.x, y + v.y);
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
    public Vector2 sub(Vector2 v) {
        return set(x - v.x, y - v.y);
    }

    /// Multiplies both components.
    ///
    /// #### Parameters
    ///
    /// - `s`: the factor
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector2 multiplyScalar(float s) {
        return set(x * s, y * s);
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
    public float dot(Vector2 v) {
        return x * v.x + y * v.y;
    }

    /// Returns the length.
    ///
    /// #### Returns
    ///
    /// the length
    public float length() {
        return (float) Math.sqrt(x * x + y * y);
    }

    /// Returns the distance to another point.
    ///
    /// #### Parameters
    ///
    /// - `v`: the other point
    ///
    /// #### Returns
    ///
    /// the distance
    public float distanceTo(Vector2 v) {
        float dx = x - v.x;
        float dy = y - v.y;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /// Scales to length 1; a zero vector stays zero.
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector2 normalize() {
        float l = length();
        return l == 0f ? this : multiplyScalar(1f / l);
    }

    /// Moves toward another vector.
    ///
    /// #### Parameters
    ///
    /// - `v`: the target
    ///
    /// - `alpha`: 0 keeps this vector, 1 reaches `v`
    ///
    /// #### Returns
    ///
    /// this vector
    public Vector2 lerp(Vector2 v, float alpha) {
        return set(x + (v.x - x) * alpha, y + (v.y - y) * alpha);
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ")";
    }
}
