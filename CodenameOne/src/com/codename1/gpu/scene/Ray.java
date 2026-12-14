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

/// A half line from an origin, as three.js `Ray`. A `Raycaster`'s `ray`
/// shares its `origin` and `direction`.
public class Ray {
    /// The start.
    public final Vector3 origin;
    /// The unit direction.
    public final Vector3 direction;

    /// Creates a ray from the origin down -Z.
    public Ray() {
        this(new Vector3(), new Vector3(0f, 0f, -1f), true);
    }

    /// Creates a ray.
    ///
    /// #### Parameters
    ///
    /// - `origin`: the start; copied
    ///
    /// - `direction`: the direction; copied and normalized
    public Ray(Vector3 origin, Vector3 direction) {
        this(origin.copy(), direction.copy().normalize(), true);
    }

    Ray(Vector3 origin, Vector3 direction, boolean share) {
        this.origin = share ? origin : origin.copy();
        this.direction = share ? direction : direction.copy();
    }

    /// Writes the point at a distance along the ray into `target`.
    ///
    /// #### Parameters
    ///
    /// - `t`: the distance
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 at(float t, Vector3 target) {
        return target.set(origin.x + direction.x * t, origin.y + direction.y * t, origin.z + direction.z * t);
    }

    /// Returns the distance from a point to the ray.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// the distance
    public float distanceToPoint(Vector3 p) {
        float t = Math.max(0f, (p.x - origin.x) * direction.x + (p.y - origin.y) * direction.y
                + (p.z - origin.z) * direction.z);
        return at(t, new Vector3()).distanceTo(p);
    }

    /// Writes where the ray meets a plane into `target`.
    ///
    /// #### Parameters
    ///
    /// - `plane`: the plane
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`, or null when the ray misses
    public Vector3 intersectPlane(Plane plane, Vector3 target) {
        float denom = plane.normal.dot(direction);
        if (denom == 0f) {
            return plane.distanceToPoint(origin) == 0f ? target.copyFrom(origin) : null;
        }
        float t = -(origin.dot(plane.normal) + plane.constant) / denom;
        return t < 0f ? null : at(t, target);
    }

    /// Writes where the ray first meets a sphere into `target`.
    ///
    /// #### Parameters
    ///
    /// - `sphere`: the sphere
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`, or null when the ray misses
    public Vector3 intersectSphere(Sphere sphere, Vector3 target) {
        float ox = sphere.center.x - origin.x;
        float oy = sphere.center.y - origin.y;
        float oz = sphere.center.z - origin.z;
        float tca = ox * direction.x + oy * direction.y + oz * direction.z;
        float d2 = ox * ox + oy * oy + oz * oz - tca * tca;
        float r2 = sphere.radius * sphere.radius;
        if (d2 > r2) {
            return null;
        }
        float thc = (float) Math.sqrt(r2 - d2);
        float t0 = tca - thc;
        float t1 = tca + thc;
        if (t1 < 0f) {
            return null;
        }
        return at(t0 < 0f ? t1 : t0, target);
    }

    /// Writes where the ray first meets a box into `target`.
    ///
    /// #### Parameters
    ///
    /// - `box`: the box
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`, or null when the ray misses
    public Vector3 intersectBox(Box3 box, Vector3 target) {
        float tmin = -Float.MAX_VALUE;
        float tmax = Float.MAX_VALUE;
        float[] o = {origin.x, origin.y, origin.z};
        float[] d = {direction.x, direction.y, direction.z};
        float[] lo = {box.min.x, box.min.y, box.min.z};
        float[] hi = {box.max.x, box.max.y, box.max.z};
        for (int i = 0; i < 3; i++) {
            if (d[i] == 0f) {
                if (o[i] < lo[i] || o[i] > hi[i]) {
                    return null;
                }
                continue;
            }
            float a = (lo[i] - o[i]) / d[i];
            float b = (hi[i] - o[i]) / d[i];
            tmin = Math.max(tmin, Math.min(a, b));
            tmax = Math.min(tmax, Math.max(a, b));
        }
        if (tmax < 0f || tmin > tmax) {
            return null;
        }
        return at(tmin >= 0f ? tmin : tmax, target);
    }

    /// Returns whether the ray meets a box.
    ///
    /// #### Parameters
    ///
    /// - `box`: the box
    ///
    /// #### Returns
    ///
    /// true if it does
    public boolean intersectsBox(Box3 box) {
        return intersectBox(box, new Vector3()) != null;
    }
}
