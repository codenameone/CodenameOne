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

import com.codename1.gpu.Camera;

/// The base of the scene cameras (three.js `Camera`). A camera is an
/// `Object3D` that looks down its local -Z axis; move it with `position` and
/// aim it with `lookAt`. The renderer converts it to an engine
/// `com.codename1.gpu.Camera` each frame.
public abstract class SceneCamera extends Object3D {
    /// Near clipping distance.
    public float near = 0.1f;
    /// Far clipping distance.
    public float far = 2000f;
    private final Camera engine = new Camera();
    private float lastViewAspect = 1f;

    @Override
    protected boolean lookAtFlipsForward() {
        return true;
    }

    /// Applies the projection to the engine camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the engine camera
    ///
    /// - `viewAspect`: the viewport's width over height
    protected abstract void applyProjection(Camera camera, float viewAspect);

    /// The engine camera for this frame, from the world matrix and
    /// projection. Call after `updateMatrixWorld`.
    ///
    /// #### Parameters
    ///
    /// - `viewAspect`: the viewport's width over height
    ///
    /// #### Returns
    ///
    /// the engine camera
    public Camera toEngineCamera(float viewAspect) {
        if (viewAspect > 0f) {
            lastViewAspect = viewAspect;
        }
        float[] m = getMatrixWorld();
        float ex = m[12];
        float ey = m[13];
        float ez = m[14];
        engine.setPosition(ex, ey, ez);
        engine.setTarget(ex - m[8], ey - m[9], ez - m[10]);
        engine.setUp(m[4], m[5], m[6]);
        applyProjection(engine, viewAspect);
        return engine;
    }

    /// The view aspect of the last `toEngineCamera` call, which the renderer
    /// makes every frame; 1 before the first frame.
    ///
    /// #### Returns
    ///
    /// width over height
    public float getLastViewAspect() {
        return lastViewAspect;
    }

    /// The camera's zoom, which `LOD` divides distances by; 1 by default.
    float zoomFactor() {
        return 1f;
    }
}
