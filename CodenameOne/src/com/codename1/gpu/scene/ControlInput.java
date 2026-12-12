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

/// Pointer bookkeeping the controls share: pixel deltas and normalized
/// device coordinates of a view's pointer events.
final class ControlInput {
    private ControlInput() {
    }

    static float ndcX(Component view, ActionEvent e) {
        int w = Math.max(1, view.getWidth());
        return 2f * (e.getX() - view.getAbsoluteX()) / w - 1f;
    }

    static float ndcY(Component view, ActionEvent e) {
        int h = Math.max(1, view.getHeight());
        return 1f - 2f * (e.getY() - view.getAbsoluteY()) / h;
    }

    /// The camera's right, up and back axes in its parent's space, which is
    /// where its position lives; `q` is scratch.
    static void cameraAxes(Object3D camera, float[] q, float[] right, float[] up, float[] back) {
        camera.getQuaternion(q);
        right[0] = 1f;
        right[1] = 0f;
        right[2] = 0f;
        up[0] = 0f;
        up[1] = 1f;
        up[2] = 0f;
        back[0] = 0f;
        back[1] = 0f;
        back[2] = 1f;
        com.codename1.gpu.Quaternion.rotateVector(q, right);
        com.codename1.gpu.Quaternion.rotateVector(q, up);
        com.codename1.gpu.Quaternion.rotateVector(q, back);
    }

    /// The camera's back axis in world space, for planes the raycaster meets.
    static void worldBack(Object3D camera, Vector3 back) {
        camera.updateMatrixWorld();
        float[] m = camera.getMatrixWorld();
        back.set(m[8], m[9], m[10]).normalize();
    }
}
