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

/// Flies a camera like an aircraft, as three.js `FlyControls`: it moves
/// along its own axes and turns about them, including roll.
///
/// three.js reads the keyboard (W/S forward and back, A/D sideways, R/F up
/// and down, Q/E roll, arrows to turn). Phones usually have no keyboard, so
/// the same input comes in through `keyDown`/`keyUp` with those characters,
/// or directly through `setMovement`, `setTurn` and `setRoll` from an
/// on-screen stick or a game controller. Dragging on the view turns the
/// camera, as three.js `dragToLook`.
public class FlyControls implements Controls {
    /// Whether input is applied.
    public boolean enabled = true;
    /// Units per second at full movement.
    public float movementSpeed = 1f;
    /// Radians per second at full roll.
    public float rollSpeed = 0.5f;
    /// Radians of turn per pixel dragged.
    public float dragSpeed = 0.004f;
    /// Flies forward without input, as three.js `autoForward`.
    public boolean autoForward;

    private final Object3D camera;
    private float forward;
    private float strafe;
    private float lift;
    private float yaw;
    private float pitch;
    private float roll;
    private final int[] keys = new int[8]; // NOPMD SingularField - held keys persist between keyDown and keyUp calls
    private float totalDx;
    private float totalDy;
    private float appliedDx;
    private float appliedDy;
    private int lastX;
    private int lastY;
    private final float[] q = new float[4];
    private final float[] local = new float[4];
    private final float[] out = new float[4];
    private final float[] move = new float[3];

    /// Creates controls for a camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera, or any object, to fly
    public FlyControls(Object3D camera) {
        this.camera = camera;
    }

    /// Sets the movement, each -1 to 1, along the camera's axes.
    ///
    /// #### Parameters
    ///
    /// - `forward`: forward, negative backward
    ///
    /// - `right`: right, negative left
    ///
    /// - `up`: up, negative down
    public void setMovement(float forward, float right, float up) {
        this.forward = forward;
        this.strafe = right;
        this.lift = up;
    }

    /// Sets the turn rate, each -1 to 1, in units of `rollSpeed`.
    ///
    /// #### Parameters
    ///
    /// - `yaw`: turn right, negative left
    ///
    /// - `pitch`: nose up, negative down
    public void setTurn(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /// Sets the roll rate, -1 to 1, in units of `rollSpeed`.
    ///
    /// #### Parameters
    ///
    /// - `roll`: roll right (clockwise), negative left
    public void setRoll(float roll) {
        this.roll = roll;
    }

    /// A key went down: W, S, A, D, R, F, Q, E, case insensitive.
    ///
    /// #### Parameters
    ///
    /// - `key`: the character
    public void keyDown(char key) {
        setKey(key, 1);
    }

    /// A key went up.
    ///
    /// #### Parameters
    ///
    /// - `key`: the character
    public void keyUp(char key) {
        setKey(key, 0);
    }

    private void setKey(char key, int down) {
        int slot = "wsadrfqe".indexOf(Character.toLowerCase(key));
        if (slot < 0) {
            return;
        }
        keys[slot] = down;
        setMovement(keys[0] - keys[1], keys[3] - keys[2], keys[4] - keys[5]);
        setRoll(keys[7] - keys[6]);
    }

    /// Turns by a drag of some pixels.
    ///
    /// #### Parameters
    ///
    /// - `dxPixels`: horizontal drag
    ///
    /// - `dyPixels`: vertical drag
    public void look(float dxPixels, float dyPixels) {
        if (enabled) {
            totalDx += dxPixels;
            totalDy += dyPixels;
        }
    }

    @Override
    public boolean update(float deltaSeconds) {
        float dx = totalDx - appliedDx;
        float dy = totalDy - appliedDy;
        appliedDx += dx;
        appliedDy += dy;
        if (!enabled) {
            return false;
        }
        float turnYaw = -yaw * rollSpeed * deltaSeconds - dx * dragSpeed;
        float turnPitch = pitch * rollSpeed * deltaSeconds - dy * dragSpeed;
        float turnRoll = -roll * rollSpeed * deltaSeconds;
        boolean moved = false;
        camera.getQuaternion(q);
        if (turnYaw != 0f || turnPitch != 0f || turnRoll != 0f) {
            // a small rotation about the camera's own axes, applied on the right
            float len = (float) Math.sqrt(turnYaw * turnYaw + turnPitch * turnPitch + turnRoll * turnRoll);
            Quaternion.setAxisAngle(local, len, turnPitch / len, turnYaw / len, turnRoll / len);
            Quaternion.multiply(q, local, out);
            Quaternion.normalize(out);
            camera.setQuaternion(out);
            Quaternion.copy(out, q);
            moved = true;
        }
        float f = autoForward ? Math.max(forward, 1f) : forward;
        if (f != 0f || strafe != 0f || lift != 0f) {
            float step = movementSpeed * deltaSeconds;
            move[0] = strafe * step;
            move[1] = lift * step;
            move[2] = -f * step;
            Quaternion.rotateVector(q, move);
            Vector3 p = camera.position;
            p.set(p.x + move[0], p.y + move[1], p.z + move[2]);
            moved = true;
        }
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
                    look(e.getX() - lastX, e.getY() - lastY);
                    lastX = e.getX();
                    lastY = e.getY();
                }
            }
        });
        view.addPointerReleasedListener(e -> active[0] = false);
    }
}
