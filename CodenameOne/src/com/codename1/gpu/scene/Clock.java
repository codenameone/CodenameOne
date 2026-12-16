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

/// Measures time between frames, as three.js `Clock`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1), new MeshStandardMaterial(0x44aa88));
/// scene.add(cube);
/// Clock clock = new Clock();
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// view.setAnimationLoop(t -> cube.rotation.y += clock.getDelta());
/// ```
public class Clock {
    private long start = -1;
    private long last;

    /// Seconds since the previous `getDelta` call (or the first call to
    /// either method), and starts the clock if needed.
    ///
    /// #### Returns
    ///
    /// the delta in seconds
    public float getDelta() {
        long now = System.currentTimeMillis();
        if (start < 0) {
            start = now;
            last = now;
            return 0f;
        }
        float d = (now - last) / 1000f;
        last = now;
        return d;
    }

    /// Seconds since the clock started.
    ///
    /// #### Returns
    ///
    /// the elapsed time in seconds
    public float getElapsedTime() {
        long now = System.currentTimeMillis();
        if (start < 0) {
            start = now;
            last = now;
        }
        return (now - start) / 1000f;
    }
}
