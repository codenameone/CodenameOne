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

import com.codename1.util.MathUtil;

import com.codename1.gpu.Camera;

/// A camera with perspective, as three.js `PerspectiveCamera`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// scene.add(new MeshNode(new TorusKnotGeometry(), new MeshStandardMaterial(0xffaa33)));
/// scene.add(new DirectionalLight(0xffffff, 1.5f));
/// PerspectiveCamera camera = new PerspectiveCamera(75, 0, 0.1f, 1000);
/// camera.position.z = 5;
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
///
/// With `aspect` left at 0, the renderer uses the view's own aspect each
/// frame, so the usual three.js resize handler is not needed.
public class PerspectiveCamera extends SceneCamera {
    /// Vertical field of view in degrees.
    public float fov = 50f;
    /// Width over height; 0 follows the view.
    public float aspect;
    /// Zoom factor; divides the field of view.
    public float zoom = 1f;

    /// Creates a 50 degree camera that follows the view's aspect.
    public PerspectiveCamera() {
    }

    /// Creates a camera that follows the view aspect.
    ///
    /// #### Parameters
    ///
    /// - `fov`: vertical field of view in degrees
    public PerspectiveCamera(float fov) {
        this(fov, 0f, 0.1f, 2000f);
    }

    /// Creates a camera.
    ///
    /// #### Parameters
    ///
    /// - `fov`: vertical field of view in degrees
    ///
    /// - `aspect`: width over height; 0 follows the view
    public PerspectiveCamera(float fov, float aspect) {
        this(fov, aspect, 0.1f, 2000f);
    }

    /// Creates a camera.
    ///
    /// #### Parameters
    ///
    /// - `fov`: vertical field of view in degrees
    ///
    /// - `aspect`: width over height; 0 follows the view
    ///
    /// - `near`: near clipping distance
    public PerspectiveCamera(float fov, float aspect, float near) {
        this(fov, aspect, near, 2000f);
    }

    /// Creates a camera.
    ///
    /// #### Parameters
    ///
    /// - `fov`: vertical field of view in degrees
    ///
    /// - `aspect`: width over height; 0 follows the view. three.js code
    ///   usually passes `innerWidth / innerHeight`, which can stay or become 0
    ///
    /// - `near`: near clipping distance
    ///
    /// - `far`: far clipping distance
    public PerspectiveCamera(float fov, float aspect, float near, float far) {
        this.fov = fov;
        this.aspect = aspect;
        this.near = near;
        this.far = far;
    }

    /// Kept so ported resize code compiles; the projection is rebuilt every
    /// frame anyway.
    public void updateProjectionMatrix() {
    }

    @Override
    protected void applyProjection(Camera camera, float viewAspect) {
        float f = fov;
        if (zoom > 0f && zoom != 1f) {
            f = (float) Math.toDegrees(2 * MathUtil.atan(Math.tan(Math.toRadians(fov) / 2) / zoom));
        }
        camera.setPerspective(f, near, far);
        camera.setAspect(aspect > 0f ? aspect : viewAspect);
    }

    @Override
    float zoomFactor() {
        return zoom;
    }
}
