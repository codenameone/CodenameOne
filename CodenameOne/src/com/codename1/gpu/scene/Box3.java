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

/// An axis aligned box, as three.js `Box3`: bounds for framing a camera,
/// placing a model on the floor and cheap overlap tests. A new box is empty.
public class Box3 {
    /// The lowest corner.
    public final Vector3 min = new Vector3(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
    /// The highest corner.
    public final Vector3 max = new Vector3(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);

    /// Creates an empty box.
    public Box3() {
    }

    /// Creates a box from two corners.
    ///
    /// #### Parameters
    ///
    /// - `min`: the lowest corner
    ///
    /// - `max`: the highest corner
    public Box3(Vector3 min, Vector3 max) {
        this.min.copyFrom(min);
        this.max.copyFrom(max);
    }

    /// Empties the box.
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 makeEmpty() {
        min.set(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
        max.set(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
        return this;
    }

    /// Returns whether the box holds no point.
    ///
    /// #### Returns
    ///
    /// true if empty
    public boolean isEmpty() {
        return max.x < min.x || max.y < min.y || max.z < min.z;
    }

    /// Grows the box to hold a point.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// - `z`: z
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 expandByPoint(float x, float y, float z) {
        min.set(Math.min(min.x, x), Math.min(min.y, y), Math.min(min.z, z));
        max.set(Math.max(max.x, x), Math.max(max.y, y), Math.max(max.z, z));
        return this;
    }

    /// Grows the box to hold a point.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 expandByPoint(Vector3 p) {
        return expandByPoint(p.x, p.y, p.z);
    }

    /// Grows the box by a margin on every side.
    ///
    /// #### Parameters
    ///
    /// - `s`: the margin
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 expandByScalar(float s) {
        min.set(min.x - s, min.y - s, min.z - s);
        max.set(max.x + s, max.y + s, max.z + s);
        return this;
    }

    /// Sets the box to the bounds of packed x, y, z positions.
    ///
    /// #### Parameters
    ///
    /// - `xyz`: the positions
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 setFromArray(float[] xyz) {
        makeEmpty();
        for (int i = 0; i + 2 < xyz.length; i += 3) {
            expandByPoint(xyz[i], xyz[i + 1], xyz[i + 2]);
        }
        return this;
    }

    /// Sets the box to the world space bounds of an object and every mesh
    /// under it, updating their world matrices first.
    ///
    /// #### Parameters
    ///
    /// - `object`: the root
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 setFromObject(Object3D object) {
        makeEmpty();
        return expandByObject(object);
    }

    /// Grows the box to the world space bounds of an object and every mesh
    /// under it.
    ///
    /// #### Parameters
    ///
    /// - `object`: the root
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 expandByObject(Object3D object) {
        object.updateMatrixWorld();
        object.traverse(new Object3D.Visitor() {
            @Override
            public void visit(Object3D o) {
                if (o instanceof MeshNode && ((MeshNode) o).geometry != null) {
                    float[] p = ((MeshNode) o).geometry.getPositions();
                    float[] m = o.getMatrixWorld();
                    if (p == null) {
                        return;
                    }
                    for (int i = 0; i + 2 < p.length; i += 3) {
                        float x = p[i];
                        float y = p[i + 1];
                        float z = p[i + 2];
                        expandByPoint(m[0] * x + m[4] * y + m[8] * z + m[12],
                                m[1] * x + m[5] * y + m[9] * z + m[13],
                                m[2] * x + m[6] * y + m[10] * z + m[14]);
                    }
                }
            }
        });
        return this;
    }

    /// Writes the centre into a vector.
    ///
    /// #### Parameters
    ///
    /// - `target`: receives the centre
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getCenter(Vector3 target) {
        return isEmpty() ? target.set(0f, 0f, 0f)
                : target.set((min.x + max.x) * 0.5f, (min.y + max.y) * 0.5f, (min.z + max.z) * 0.5f);
    }

    /// Writes the width, height and depth into a vector.
    ///
    /// #### Parameters
    ///
    /// - `target`: receives the size
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getSize(Vector3 target) {
        return isEmpty() ? target.set(0f, 0f, 0f) : target.set(max.x - min.x, max.y - min.y, max.z - min.z);
    }

    /// Returns whether a point is inside or on the box.
    ///
    /// #### Parameters
    ///
    /// - `p`: the point
    ///
    /// #### Returns
    ///
    /// true if inside
    public boolean containsPoint(Vector3 p) {
        return p.x >= min.x && p.x <= max.x && p.y >= min.y && p.y <= max.y && p.z >= min.z && p.z <= max.z;
    }

    /// Returns whether two boxes overlap.
    ///
    /// #### Parameters
    ///
    /// - `b`: the other box
    ///
    /// #### Returns
    ///
    /// true if they overlap
    public boolean intersectsBox(Box3 b) {
        return b.max.x >= min.x && b.min.x <= max.x && b.max.y >= min.y && b.min.y <= max.y
                && b.max.z >= min.z && b.min.z <= max.z;
    }

    /// Grows this box to hold another.
    ///
    /// #### Parameters
    ///
    /// - `b`: the other box
    ///
    /// #### Returns
    ///
    /// this box
    public Box3 union(Box3 b) {
        if (!b.isEmpty()) {
            expandByPoint(b.min);
            expandByPoint(b.max);
        }
        return this;
    }
}
