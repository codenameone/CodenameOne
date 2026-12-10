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

import com.codename1.ui.Component;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

/// Orbits a camera around a target point, as three.js `OrbitControls`: drag
/// to rotate, pinch (or `dolly`) to zoom. `SceneView.enableOrbitControls()`
/// creates and wires one; the methods here also take input from any source.
///
/// Input arrives on the EDT and only accumulates into fields; `update()`,
/// which the view calls on the GPU thread before each frame, applies it.
public class OrbitControls {
    /// The point orbited around.
    public final Vector3 target = new Vector3();
    /// Whether input is applied.
    public boolean enabled = true;
    /// Whether motion eases out after a drag (three.js `enableDamping`).
    public boolean enableDamping = true;
    /// Fraction of the motion lost per frame when damping.
    public float dampingFactor = 0.1f;
    /// Whether zooming is allowed.
    public boolean enableZoom = true;
    /// Whether rotating is allowed.
    public boolean enableRotate = true;
    /// Radians of rotation per pixel dragged, times this.
    public float rotateSpeed = 1f;
    /// Closest distance to the target.
    public float minDistance;
    /// Farthest distance from the target.
    public float maxDistance = Float.MAX_VALUE;
    /// Lowest polar angle (0 looks straight down).
    public float minPolarAngle;
    /// Highest polar angle (PI looks straight up).
    public float maxPolarAngle = (float) Math.PI;
    /// Spins the camera around the target by itself.
    public boolean autoRotate;
    /// Speed of `autoRotate`; 2 is one turn in 30 seconds at 60 fps.
    public float autoRotateSpeed = 2f;

    private final Object3D camera;
    private float pendingTheta;
    private float pendingPhi;
    private float pendingScale = 1f;
    private float velocityTheta;
    private float velocityPhi;
    private int lastX;
    private int lastY;

    /// Creates controls for a camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera, or any object, to move
    public OrbitControls(Object3D camera) {
        this.camera = camera;
    }

    /// Rotates around the target by a drag of some pixels.
    ///
    /// #### Parameters
    ///
    /// - `dxPixels`: horizontal drag
    ///
    /// - `dyPixels`: vertical drag
    public void rotate(float dxPixels, float dyPixels) {
        if (!enabled || !enableRotate) {
            return;
        }
        pendingTheta -= dxPixels * 0.005f * rotateSpeed;
        pendingPhi -= dyPixels * 0.005f * rotateSpeed;
    }

    /// Moves toward (scale below 1) or away from (above 1) the target.
    ///
    /// #### Parameters
    ///
    /// - `scale`: the distance multiplier
    public void dolly(float scale) {
        if (!enabled || !enableZoom || scale <= 0f) {
            return;
        }
        pendingScale *= scale;
    }

    /// Applies the input since the last call; call once per frame. Returns
    /// whether the camera moved.
    ///
    /// #### Returns
    ///
    /// true if the camera moved
    public boolean update() {
        float dTheta = pendingTheta;
        float dPhi = pendingPhi;
        float scale = pendingScale;
        pendingTheta = 0f;
        pendingPhi = 0f;
        pendingScale = 1f;
        if (enableDamping) {
            velocityTheta = velocityTheta * (1f - dampingFactor) + dTheta;
            velocityPhi = velocityPhi * (1f - dampingFactor) + dPhi;
            dTheta = velocityTheta * dampingFactor * 4f;
            dPhi = velocityPhi * dampingFactor * 4f;
        }
        if (autoRotate) {
            dTheta -= (float) (2 * Math.PI / 60 / 60 * autoRotateSpeed);
        }
        Vector3 p = camera.position;
        float ox = p.x - target.x;
        float oy = p.y - target.y;
        float oz = p.z - target.z;
        float radius = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
        if (radius == 0f) {
            return false;
        }
        double theta = Math.atan2(ox, oz) + dTheta;
        double phi = Math.acos(Math.max(-1f, Math.min(1f, oy / radius))) + dPhi;
        phi = Math.max(Math.max(minPolarAngle, 0.000001), Math.min(Math.min(maxPolarAngle, Math.PI - 0.000001), phi));
        radius = Math.max(minDistance, Math.min(maxDistance, radius * scale));
        float sp = (float) Math.sin(phi);
        p.set(target.x + radius * sp * (float) Math.sin(theta),
                target.y + radius * (float) Math.cos(phi),
                target.z + radius * sp * (float) Math.cos(theta));
        camera.lookAt(target);
        return dTheta != 0f || dPhi != 0f || scale != 1f;
    }

    /// Listens to pointer drags on `view`. Pinch reaches the controls through
    /// `SceneView.pinch`, which calls `dolly`.
    ///
    /// #### Parameters
    ///
    /// - `view`: the component that receives the gestures
    public void attach(final Component view) {
        final boolean[] active = new boolean[1];
        view.addPointerPressedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                active[0] = true;
                lastX = e.getX();
                lastY = e.getY();
            }
        });
        view.addPointerDraggedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!active[0]) {
                    return;
                }
                rotate(e.getX() - lastX, e.getY() - lastY);
                lastX = e.getX();
                lastY = e.getY();
            }
        });
        view.addPointerReleasedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                active[0] = false;
            }
        });
    }
}
