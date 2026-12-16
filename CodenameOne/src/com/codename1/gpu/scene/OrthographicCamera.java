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

/// A camera without perspective, as three.js `OrthographicCamera`. The engine
/// camera is centred, so the frustum is given by its height; `left`,
/// `right`, `top` and `bottom` follow the three.js constructor and their
/// vertical extent (`top - bottom`) is used, with the width following the
/// view's aspect.
public class OrthographicCamera extends SceneCamera {
    /// Left plane.
    public float left = -1f;
    /// Right plane.
    public float right = 1f;
    /// Top plane.
    public float top = 1f;
    /// Bottom plane.
    public float bottom = -1f;
    /// Zoom factor; divides the visible height.
    public float zoom = 1f;

    /// Creates a camera showing 2 units vertically.
    public OrthographicCamera() {
    }

    /// Creates a camera.
    ///
    /// #### Parameters
    ///
    /// - `left`: left plane
    ///
    /// - `right`: right plane
    ///
    /// - `top`: top plane
    ///
    /// - `bottom`: bottom plane
    ///
    /// - `near`: near clipping distance
    ///
    /// - `far`: far clipping distance
    public OrthographicCamera(float left, float right, float top, float bottom, float near, float far) {
        this.left = left;
        this.right = right;
        this.top = top;
        this.bottom = bottom;
        this.near = near;
        this.far = far;
    }

    /// Kept so ported resize code compiles.
    public void updateProjectionMatrix() {
    }

    @Override
    protected void applyProjection(Camera camera, float viewAspect) {
        camera.setOrthographic(Math.abs(top - bottom) / Math.max(0.0001f, zoom), near, far);
        camera.setAspect(viewAspect);
    }

    @Override
    float zoomFactor() {
        return zoom;
    }
}
