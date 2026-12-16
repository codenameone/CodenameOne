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

/// The world space bounding box of an object as twelve lines, as three.js
/// `BoxHelper`. It follows the object every frame.
public class BoxHelper extends LineSegments {
    private Object3D object;
    private final Box3 box = new Box3();
    private final float[] corners = new float[72]; // NOPMD SingularField - reused scratch; a local would allocate every frame
    private final float[] lo = new float[3];
    private final float[] hi = new float[3];
    private final float[] p = new float[3];

    /// Creates a yellow box around an object.
    ///
    /// #### Parameters
    ///
    /// - `object`: the object
    public BoxHelper(Object3D object) {
        this(object, 0xffff00);
    }

    /// Creates a box around an object.
    ///
    /// #### Parameters
    ///
    /// - `object`: the object
    ///
    /// - `color`: the line colour
    public BoxHelper(Object3D object, int color) {
        super(new BufferGeometry(), new LineBasicMaterial(color));
        this.object = object;
        frustumCulled = false;
        update();
    }

    /// Changes the object followed.
    ///
    /// #### Parameters
    ///
    /// - `object`: the object
    ///
    /// #### Returns
    ///
    /// this helper
    public BoxHelper setFromObject(Object3D object) {
        this.object = object;
        update();
        return this;
    }

    /// Re-reads the object's bounds.
    public void update() {
        if (object == null) {
            return;
        }
        box.setFromObject(object);
        if (box.isEmpty()) {
            geometry.updatePositions(new float[0]);
            return;
        }
        float[] lo = this.lo;
        float[] hi = this.hi;
        float[] p = this.p;
        lo[0] = box.min.x;
        lo[1] = box.min.y;
        lo[2] = box.min.z;
        hi[0] = box.max.x;
        hi[1] = box.max.y;
        hi[2] = box.max.z;
        int k = 0;
        // the 12 edges: 4 along each axis
        for (int axis = 0; axis < 3; axis++) {
            int a1 = (axis + 1) % 3;
            int a2 = (axis + 2) % 3;
            for (int c = 0; c < 4; c++) {
                for (int end = 0; end < 2; end++) {
                    p[axis] = end == 0 ? lo[axis] : hi[axis];
                    p[a1] = (c & 1) == 0 ? lo[a1] : hi[a1];
                    p[a2] = (c & 2) == 0 ? lo[a2] : hi[a2];
                    corners[k++] = p[0];
                    corners[k++] = p[1];
                    corners[k++] = p[2];
                }
            }
        }
        geometry.updatePositions(corners);
    }

    @Override
    void beforeRender(SceneCamera camera) {
        update();
    }
}
