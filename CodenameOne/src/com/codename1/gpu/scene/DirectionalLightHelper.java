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

/// A square at a directional light and a line to its target, as three.js
/// `DirectionalLightHelper`. It follows the light every frame.
public class DirectionalLightHelper extends Group {
    private final DirectionalLight light;
    private final float size;
    private final LineSegments lines;
    private final float[] p = new float[5 * 6];
    private final Vector3 at = new Vector3();

    /// Creates a helper of size 1 in the light's colour.
    ///
    /// #### Parameters
    ///
    /// - `light`: the light
    public DirectionalLightHelper(DirectionalLight light) {
        this(light, 1f, light.color);
    }

    /// Creates a helper.
    ///
    /// #### Parameters
    ///
    /// - `light`: the light
    ///
    /// - `size`: the square's side
    ///
    /// - `color`: the line colour
    public DirectionalLightHelper(DirectionalLight light, float size, int color) {
        this.light = light;
        this.size = size;
        lines = new LineSegments(new BufferGeometry(), new LineBasicMaterial(color));
        lines.frustumCulled = false;
        add(lines);
        update();
    }

    /// Re-reads the light.
    public void update() {
        light.updateMatrixWorld();
        light.getWorldPosition(at);
        Vector3 dir = light.target.copy().sub(at);
        if (dir.length() == 0f) {
            dir.set(0f, -1f, 0f);
        }
        dir.normalize();
        Vector3 up = Math.abs(dir.y) > 0.99f ? new Vector3(1f, 0f, 0f) : new Vector3(0f, 1f, 0f);
        Vector3 u = dir.copy().cross(up).normalize().multiplyScalar(size / 2f);
        Vector3 v = u.copy().cross(dir).normalize().multiplyScalar(size / 2f);
        Vector3[] c = {
            at.copy().add(u).add(v), at.copy().sub(u).add(v), at.copy().sub(u).sub(v), at.copy().add(u).sub(v),
        };
        int k = 0;
        for (int i = 0; i < 4; i++) {
            k = put(k, c[i], c[(i + 1) % 4]);
        }
        put(k, at, light.target);
        lines.geometry.updatePositions(p);
    }

    private int put(int k, Vector3 a, Vector3 b) {
        p[k] = a.x;
        p[k + 1] = a.y;
        p[k + 2] = a.z;
        p[k + 3] = b.x;
        p[k + 4] = b.y;
        p[k + 5] = b.z;
        return k + 6;
    }

    @Override
    void beforeRender(SceneCamera camera) {
        update();
    }
}
