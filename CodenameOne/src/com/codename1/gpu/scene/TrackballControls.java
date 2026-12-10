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

import com.codename1.gpu.Quaternion;
import com.codename1.ui.Component;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

/// Rotates a camera freely around a target, as three.js
/// `TrackballControls`: unlike `OrbitControls` there is no up direction to
/// keep, so the view can roll over the poles. `target` and the camera's
/// position are in the camera's parent's space; with the camera directly in
/// the scene, as usual, that is world space. Drag to rotate; `zoom` and
/// `pan` take input from any source (`SceneView` sends pinches to `zoom`).
public class TrackballControls implements Controls {
    /// The point rotated around.
    public final Vector3 target = new Vector3();
    /// Whether input is applied.
    public boolean enabled = true;
    /// Radians per pixel dragged, times this.
    public float rotateSpeed = 1f;
    /// Whether zooming is allowed.
    public boolean noZoom;
    /// Whether panning is allowed.
    public boolean noPan;
    /// Whether rotating is allowed.
    public boolean noRotate;
    /// Whether motion stops at once when the drag ends (three.js
    /// `staticMoving`); otherwise it eases out.
    public boolean staticMoving;
    /// Fraction of the motion lost per frame when easing.
    public float dynamicDampingFactor = 0.2f;
    /// Closest distance to the target.
    public float minDistance;
    /// Farthest distance from the target.
    public float maxDistance = Float.MAX_VALUE;

    private final Object3D camera;
    // EDT side: running totals; GPU side: how much of them has been applied
    private float totalDx;
    private float totalDy;
    private float totalZoom = 1f;
    private float totalPanX;
    private float totalPanY;
    private float appliedDx;
    private float appliedDy;
    private float appliedZoom = 1f;
    private float appliedPanX;
    private float appliedPanY;
    private float velocityX;
    private float velocityY;
    private int lastX;
    private int lastY;
    private final float[] right = new float[3];
    private final float[] up = new float[3];
    private final float[] back = new float[3];
    private final float[] q = new float[4];
    private final float[] spin = new float[4];
    private final float[] offset = new float[3]; // NOPMD SingularField - reused scratch; a local would allocate every frame
    private final float[] turned = new float[4];

    /// Creates controls for a camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera, or any object, to move
    public TrackballControls(Object3D camera) {
        this.camera = camera;
    }

    /// Rotates by a drag of some pixels.
    ///
    /// #### Parameters
    ///
    /// - `dxPixels`: horizontal drag
    ///
    /// - `dyPixels`: vertical drag
    public void rotate(float dxPixels, float dyPixels) {
        if (enabled && !noRotate) {
            totalDx += dxPixels;
            totalDy += dyPixels;
        }
    }

    /// Moves toward (below 1) or away from (above 1) the target.
    ///
    /// #### Parameters
    ///
    /// - `scale`: the distance multiplier
    public void zoom(float scale) {
        if (enabled && !noZoom && scale > 0f) {
            totalZoom *= scale;
        }
    }

    /// Moves the camera and target sideways, in fractions of the distance.
    ///
    /// #### Parameters
    ///
    /// - `dx`: rightward
    ///
    /// - `dy`: upward
    public void pan(float dx, float dy) {
        if (enabled && !noPan) {
            totalPanX += dx;
            totalPanY += dy;
        }
    }

    @Override
    public boolean update(float deltaSeconds) {
        float dx = totalDx - appliedDx;
        float dy = totalDy - appliedDy;
        appliedDx += dx;
        appliedDy += dy;
        float zoom = totalZoom / appliedZoom;
        appliedZoom *= zoom;
        float px = totalPanX - appliedPanX;
        float py = totalPanY - appliedPanY;
        appliedPanX += px;
        appliedPanY += py;
        if (staticMoving) {
            velocityX = dx;
            velocityY = dy;
        } else {
            velocityX = velocityX * (1f - dynamicDampingFactor) + dx * dynamicDampingFactor * 4f;
            velocityY = velocityY * (1f - dynamicDampingFactor) + dy * dynamicDampingFactor * 4f;
        }
        Vector3 p = camera.position;
        offset[0] = p.x - target.x;
        offset[1] = p.y - target.y;
        offset[2] = p.z - target.z;
        ControlInput.cameraAxes(camera, q, right, up, back);
        boolean moved = false;
        float pixels = (float) Math.sqrt(velocityX * velocityX + velocityY * velocityY);
        if (pixels > 1e-4f) {
            // drag right turns the scene right: the camera swings left about
            // its up axis, and down about its right axis for a drag down
            float ax = up[0] * velocityX + right[0] * velocityY;
            float ay = up[1] * velocityX + right[1] * velocityY;
            float az = up[2] * velocityX + right[2] * velocityY;
            float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            Quaternion.setAxisAngle(spin, -pixels * 0.005f * rotateSpeed, ax / len, ay / len, az / len);
            Quaternion.rotateVector(spin, offset);
            camera.getQuaternion(q);
            Quaternion.multiply(spin, q, turned);
            Quaternion.normalize(turned);
            camera.setQuaternion(turned);
            moved = true;
        }
        float dist = (float) Math.sqrt(offset[0] * offset[0] + offset[1] * offset[1] + offset[2] * offset[2]);
        if (zoom != 1f && dist > 0f) {
            float nd = Math.max(minDistance, Math.min(maxDistance, dist * zoom));
            float k = nd / dist;
            offset[0] *= k;
            offset[1] *= k;
            offset[2] *= k;
            dist = nd;
            moved = true;
        }
        if (px != 0f || py != 0f) {
            float sx = (right[0] * px + up[0] * py) * dist;
            float sy = (right[1] * px + up[1] * py) * dist;
            float sz = (right[2] * px + up[2] * py) * dist;
            target.set(target.x + sx, target.y + sy, target.z + sz);
            moved = true;
        }
        p.set(target.x + offset[0], target.y + offset[1], target.z + offset[2]);
        return moved;
    }

    @Override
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
                if (active[0]) {
                    rotate(e.getX() - lastX, e.getY() - lastY);
                    lastX = e.getX();
                    lastY = e.getY();
                }
            }
        });
        view.addPointerReleasedListener(e -> active[0] = false);
    }
}
