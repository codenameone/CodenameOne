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

/// An infinite plane, as three.js `Plane`: the points `p` where
/// `normal . p + constant == 0`. Used for ground picking with a `Raycaster`
/// and for clipping maths.
public class Plane {
    /// The unit normal.
    public final Vector3 normal = new Vector3(1f, 0f, 0f);
    /// The signed distance from the origin along the negated normal.
    public float constant;

    /// Creates the plane x = 0.
    public Plane() {
    }

    /// Creates a plane.
    ///
    /// #### Parameters
    ///
    /// - `normal`: the unit normal
    ///
    /// - `constant`: the constant
    public Plane(Vector3 normal, float constant) {
        this.normal.copyFrom(normal);
        this.constant = constant;
    }

    /// Sets the plane from a normal and a point on it.
    ///
    /// #### Parameters
    ///
    /// - `n`: the normal; it is normalized
    ///
    /// - `p`: a point on the plane
    ///
    /// #### Returns
    ///
    /// this plane
    public Plane setFromNormalAndCoplanarPoint(Vector3 n, Vector3 p) {
        normal.copyFrom(n).normalize();
        constant = -p.dot(normal);
        return this;
    }

    /// Sets the plane through three points, counter-clockwise seen from the
    /// side the normal faces.
    ///
    /// #### Parameters
    ///
    /// - `a`: first point
    ///
    /// - `b`: second point
    ///
    /// - `c`: third point
    ///
    /// #### Returns
    ///
    /// this plane
    public Plane setFromCoplanarPoints(Vector3 a, Vector3 b, Vector3 c) {
        Vector3 ab = b.copy().sub(a);
        Vector3 ac = c.copy().sub(a);
        return setFromNormalAndCoplanarPoint(ab.cross(ac), a);
    }

    /// Returns the signed distance of a point; positive on the normal's side.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// the distance
    public float distanceToPoint(Vector3 p) {
        return normal.dot(p) + constant;
    }

    /// Writes the closest point on the plane to `p` into `target`.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// - `target`: receives the projection
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 projectPoint(Vector3 p, Vector3 target) {
        float d = distanceToPoint(p);
        return target.set(p.x - normal.x * d, p.y - normal.y * d, p.z - normal.z * d);
    }

    /// Scales the normal to length 1, keeping the plane in place.
    ///
    /// #### Returns
    ///
    /// this plane
    public Plane normalize() {
        float l = normal.length();
        if (l > 0f) {
            normal.multiplyScalar(1f / l);
            constant /= l;
        }
        return this;
    }
}
