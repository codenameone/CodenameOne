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

import com.codename1.gpu.Matrix4;

/// The view volume of a camera as lines, as three.js `CameraHelper`: the near
/// and far rectangles, the edges joining them and lines from the eye. It
/// follows the camera every frame.
public class CameraHelper extends LineSegments {
    private static final float[][] CORNERS = {
        {-1, -1}, {1, -1}, {1, 1}, {-1, 1},
    };
    private final SceneCamera camera;
    private final float[] inv = new float[16];
    private final float[] lines = new float[(4 + 4 + 4 + 4) * 6];
    private final float[] near = new float[12];
    private final float[] far = new float[12];

    /// Creates a helper for a camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera shown
    public CameraHelper(SceneCamera camera) {
        super(new BufferGeometry(), new LineBasicMaterial(0xffaa00));
        this.camera = camera;
        frustumCulled = false;
        update();
    }

    /// Re-reads the camera.
    public void update() {
        camera.updateMatrixWorld();
        float aspect = camera.getLastViewAspect() > 0f ? camera.getLastViewAspect() : 1f;
        float[] vp = camera.toEngineCamera(aspect).getViewProjection();
        if (!Matrix4.invert(vp, inv)) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            unproject(CORNERS[i][0], CORNERS[i][1], -1f, near, i * 3);
            unproject(CORNERS[i][0], CORNERS[i][1], 1f, far, i * 3);
        }
        float[] eye = camera.getMatrixWorld();
        int k = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            k = put(k, near, i, near, j);
            k = put(k, far, i, far, j);
            k = put(k, near, i, far, i);
            System.arraycopy(eye, 12, lines, k, 3);
            System.arraycopy(near, i * 3, lines, k + 3, 3);
            k += 6;
        }
        geometry.updatePositions(lines);
    }

    private int put(int k, float[] a, int i, float[] b, int j) {
        System.arraycopy(a, i * 3, lines, k, 3);
        System.arraycopy(b, j * 3, lines, k + 3, 3);
        return k + 6;
    }

    private void unproject(float x, float y, float z, float[] out, int o) {
        float w = inv[3] * x + inv[7] * y + inv[11] * z + inv[15];
        if (w == 0f) {
            w = 1f;
        }
        out[o] = (inv[0] * x + inv[4] * y + inv[8] * z + inv[12]) / w;
        out[o + 1] = (inv[1] * x + inv[5] * y + inv[9] * z + inv[13]) / w;
        out[o + 2] = (inv[2] * x + inv[6] * y + inv[10] * z + inv[14]) / w;
    }

    @Override
    void beforeRender(SceneCamera frameCamera) {
        if (frameCamera != camera) { // NOPMD CompareObjectsWithEquals - identity is the intent
            update();
        }
    }
}
