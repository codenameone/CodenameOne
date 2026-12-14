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

/// A flat image that always faces the camera, as three.js `Sprite`: labels,
/// particles drawn one by one, glows. It is a unit square; `scale` sets its
/// size in world units and `center` the point that sits at `position`.
public class Sprite extends MeshNode {
    private static final BufferGeometry QUAD = new PlaneGeometry(1f, 1f);
    /// The anchor in the square, (0.5, 0.5) being its middle and (0, 0) its
    /// lower left corner.
    public final Vector2 center = new Vector2(0.5f, 0.5f);
    private final float[] billboard = new float[16]; // NOPMD SingularField - reused scratch; a local would allocate every frame

    /// Creates a white sprite.
    public Sprite() {
        this(new SpriteMaterial());
    }

    /// Creates a sprite.
    ///
    /// #### Parameters
    ///
    /// - `material`: usually a `SpriteMaterial`
    public Sprite(SceneMaterial material) {
        super(QUAD, material);
    }

    // Camera axes, refilled per draw rather than allocated.
    private final float[] axisRight = new float[3];
    private final float[] axisUp = new float[3];
    private final float[] axisBack = new float[3];

    @Override
    protected float[] renderMatrix(SceneCamera camera) {
        float[] w = getMatrixWorld();
        if (camera == null) {
            return w;
        }
        float[] c = camera.getMatrixWorld();
        float sx = (float) Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
        float sy = (float) Math.sqrt(w[4] * w[4] + w[5] * w[5] + w[6] * w[6]);
        float[] right = axis(c, 0, axisRight);
        float[] up = axis(c, 4, axisUp);
        float[] back = axis(c, 8, axisBack);
        float rot = material instanceof SpriteMaterial ? ((SpriteMaterial) material).rotation : 0f;
        float cos = (float) Math.cos(rot);
        float sin = (float) Math.sin(rot);
        float ox = 0.5f - center.x;
        float oy = 0.5f - center.y;
        for (int i = 0; i < 3; i++) {
            float r = right[i] * cos + up[i] * sin;
            float u = up[i] * cos - right[i] * sin;
            billboard[i] = r * sx;
            billboard[4 + i] = u * sy;
            billboard[8 + i] = back[i];
            billboard[12 + i] = w[12 + i] + r * sx * ox + u * sy * oy;
        }
        billboard[3] = 0f;
        billboard[7] = 0f;
        billboard[11] = 0f;
        billboard[15] = 1f;
        return billboard;
    }

    private static float[] axis(float[] m, int col, float[] out) {
        float x = m[col];
        float y = m[col + 1];
        float z = m[col + 2];
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        if (l == 0f) {
            out[0] = col == 0 ? 1f : 0f;
            out[1] = col == 4 ? 1f : 0f;
            out[2] = col == 8 ? 1f : 0f;
        } else {
            out[0] = x / l;
            out[1] = y / l;
            out[2] = z / l;
        }
        return out;
    }
}
