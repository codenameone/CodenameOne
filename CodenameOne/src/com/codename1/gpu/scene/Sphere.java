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

import java.util.List;

/// A sphere, as three.js `Sphere`: bounds and overlap tests.
public class Sphere {
    /// The centre.
    public final Vector3 center = new Vector3();
    /// The radius; negative means empty.
    public float radius = -1f;

    /// Creates an empty sphere.
    public Sphere() {
    }

    /// Creates a sphere.
    ///
    /// #### Parameters
    ///
    /// - `center`: the centre; copied
    ///
    /// - `radius`: the radius
    public Sphere(Vector3 center, float radius) {
        this.center.copyFrom(center);
        this.radius = radius;
    }

    /// Sets the sphere to hold points, centred on their bounding box.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points
    ///
    /// #### Returns
    ///
    /// this sphere
    public Sphere setFromPoints(List<Vector3> points) {
        Box3 b = new Box3();
        for (Vector3 p : points) {
            b.expandByPoint(p);
        }
        b.getCenter(center);
        float r = 0f;
        for (Vector3 p : points) {
            r = Math.max(r, center.distanceTo(p));
        }
        radius = points.isEmpty() ? -1f : r;
        return this;
    }

    /// Returns whether the sphere is empty.
    ///
    /// #### Returns
    ///
    /// true if empty
    public boolean isEmpty() {
        return radius < 0f;
    }

    /// Returns whether a point is inside or on the sphere.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// true if inside
    public boolean containsPoint(Vector3 p) {
        return center.distanceTo(p) <= radius;
    }

    /// Returns the signed distance from the surface; negative inside.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// the distance
    public float distanceToPoint(Vector3 p) {
        return center.distanceTo(p) - radius;
    }

    /// Returns whether two spheres overlap.
    ///
    /// #### Parameters
    ///
    /// - `s`: the other sphere
    ///
    /// #### Returns
    ///
    /// true if they overlap
    public boolean intersectsSphere(Sphere s) {
        return center.distanceTo(s.center) <= radius + s.radius;
    }

    /// Writes the box around the sphere into `target`.
    ///
    /// #### Parameters
    ///
    /// - `target`: receives the box
    ///
    /// #### Returns
    ///
    /// `target`
    public Box3 getBoundingBox(Box3 target) {
        if (isEmpty()) {
            return target.makeEmpty();
        }
        target.min.set(center.x - radius, center.y - radius, center.z - radius);
        target.max.set(center.x + radius, center.y + radius, center.z + radius);
        return target;
    }

    /// Moves and scales the sphere by a matrix, using its largest scale.
    ///
    /// #### Parameters
    ///
    /// - `m`: 16 floats, column major
    ///
    /// #### Returns
    ///
    /// this sphere
    public Sphere applyMatrix4(float[] m) {
        float x = center.x;
        float y = center.y;
        float z = center.z;
        center.set(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13],
                m[2] * x + m[6] * y + m[10] * z + m[14]);
        float sx = m[0] * m[0] + m[1] * m[1] + m[2] * m[2];
        float sy = m[4] * m[4] + m[5] * m[5] + m[6] * m[6];
        float sz = m[8] * m[8] + m[9] * m[9] + m[10] * m[10];
        radius *= (float) Math.sqrt(Math.max(sx, Math.max(sy, sz)));
        return this;
    }
}
