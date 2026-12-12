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

import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.RenderView;
import com.codename1.gpu.Renderer;
import java.util.concurrent.atomic.AtomicReference;

/// A component that draws a `Scene` every frame: the counterpart of a
/// three.js `WebGLRenderer` canvas plus `renderer.setAnimationLoop`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(75, 0, 0.1f, 1000);
/// camera.position.z = 5;
/// MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1), new MeshStandardMaterial(0x44aa88));
/// scene.add(cube, new AmbientLight(0xffffff, 0.4f), new DirectionalLight(0xffffff, 1));
///
/// SceneView view = new SceneView(scene, camera);
/// view.setAnimationLoop(time -> {
///     cube.rotation.x = time;
///     cube.rotation.y = time;
/// });
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
///
/// The animation loop runs on the GPU thread just before each frame is
/// drawn, so it may change the scene freely; it must not touch Codename One
/// UI components. Gate on `isSupported()` where 3D is essential.
public class SceneView extends RenderView {
    // Each is set on the EDT and read by the frame on the GPU thread, so each
    // is handed over through an atomic reference.
    private final AtomicReference<Scene> scene = new AtomicReference<Scene>();
    private final AtomicReference<SceneCamera> camera = new AtomicReference<SceneCamera>();
    private final AtomicReference<AnimationLoop> loop = new AtomicReference<AnimationLoop>();
    private final AtomicReference<OrbitControls> controls = new AtomicReference<OrbitControls>();
    // written on the EDT, read on the GPU thread: an immutable array swapped
    // whole, so the frame loop never sees a list mid-growth
    private final AtomicReference<Controls[]> extraControls = new AtomicReference<Controls[]>(new Controls[0]);
    private long lastControlsUpdate;
    private float lastPinchScale = 1f;

    /// Creates a view drawing a scene through a camera; it animates
    /// continuously.
    ///
    /// #### Parameters
    ///
    /// - `scene`: what to draw
    ///
    /// - `camera`: the point of view
    public SceneView(Scene scene, SceneCamera camera) {
        this(new SceneRendererAdapter(), scene, camera);
    }

    private SceneView(SceneRendererAdapter adapter, Scene scene, SceneCamera camera) {
        super(adapter);
        adapter.view = this;
        this.scene.set(scene);
        this.camera.set(camera);
        setContinuous(true);
    }

    /// Sets the code run before every frame, as three.js
    /// `renderer.setAnimationLoop`. Null stops it.
    ///
    /// #### Parameters
    ///
    /// - `loop`: receives the seconds since the view started
    ///
    /// #### Returns
    ///
    /// this view
    public SceneView setAnimationLoop(AnimationLoop loop) {
        this.loop.set(loop);
        return this;
    }

    /// The scene being drawn.
    ///
    /// #### Returns
    ///
    /// the scene
    public Scene getScene() {
        return scene.get();
    }

    /// Replaces the scene.
    ///
    /// #### Parameters
    ///
    /// - `scene`: the new scene
    public void setScene(Scene scene) {
        this.scene.set(scene);
    }

    /// The camera.
    ///
    /// #### Returns
    ///
    /// the camera
    public SceneCamera getCamera() {
        return camera.get();
    }

    /// Replaces the camera. Orbit controls from `enableOrbitControls` move to
    /// the new camera before the next frame.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the new camera
    public void setCamera(SceneCamera camera) {
        this.camera.set(camera);
    }

    /// Turns on drag to orbit, two finger pinch to zoom, for this view's
    /// camera, as three.js `new OrbitControls(camera, renderer.domElement)`.
    ///
    /// #### Returns
    ///
    /// the controls, for tuning
    public OrbitControls enableOrbitControls() {
        OrbitControls c = controls.get();
        if (c == null) {
            c = new OrbitControls(camera.get());
            c.attach(this);
            controls.set(c);
        }
        return c;
    }

    /// Attaches controls to this view and updates them before every frame,
    /// as three.js does with `controls.update()` in the animation loop. Use
    /// it for `TrackballControls`, `FlyControls`, `DragControls` and
    /// `TransformControls`; `enableOrbitControls` covers orbiting.
    ///
    /// #### Parameters
    ///
    /// - `c`: the controls
    ///
    /// #### Returns
    ///
    /// the controls
    public <T extends Controls> T addControls(T c) {
        c.attach(this);
        Controls[] old = extraControls.get();
        Controls[] next = new Controls[old.length + 1];
        System.arraycopy(old, 0, next, 0, old.length);
        next[old.length] = c;
        extraControls.set(next);
        return c;
    }

    @Override
    protected boolean pinch(float scale) {
        // Codename One reports the scale since the pinch began; the controls
        // take the change since the previous report.
        if (scale > 0f) {
            boolean used = false;
            OrbitControls orbit = controls.get();
            if (orbit != null) {
                orbit.dolly(lastPinchScale / scale);
                used = true;
            }
            Controls[] extra = extraControls.get();
            for (int i = 0; i < extra.length; i++) { // NOPMD ForLoopCanBeForeach - kept like the frame loop
                if (extra[i] instanceof TrackballControls) {
                    ((TrackballControls) extra[i]).zoom(lastPinchScale / scale);
                    used = true;
                }
            }
            if (used) {
                lastPinchScale = scale;
                return true;
            }
        }
        return super.pinch(scale);
    }

    @Override
    protected void pinchReleased(int x, int y) {
        lastPinchScale = 1f;
        super.pinchReleased(x, y);
    }

    void frame(GraphicsDevice device, SceneRenderer renderer, float t) {
        AnimationLoop l = loop.get();
        if (l != null) {
            l.frame(t);
        }
        Scene sc = scene.get();
        SceneCamera cam = camera.get();
        OrbitControls orbit = controls.get();
        // no camera, no orbiting: a pending drag must not move a camera the
        // view no longer shows
        if (orbit != null && cam != null) {
            if (orbit.getObject() != cam) { // NOPMD CompareObjectsWithEquals - identity is the intent
                orbit.setObject(cam);
            }
            orbit.update();
        }
        Controls[] extra = extraControls.get();
        if (extra.length > 0) {
            long now = System.currentTimeMillis();
            // wall clock: the only clock both CLDC and the device runtime
            // have; a backwards step is clamped to zero below
            float delta = lastControlsUpdate == 0L ? 1f / 60f : Math.max(0f, Math.min(0.1f, (now - lastControlsUpdate) / 1000f));
            lastControlsUpdate = now;
            for (int i = 0; i < extra.length; i++) { // NOPMD ForLoopCanBeForeach - per-frame loop
                extra[i].update(delta);
            }
        }
        if (sc != null && cam != null) {
            renderer.render(device, sc, cam, t);
        }
    }

    /// The code run before every frame.
    public interface AnimationLoop {
        /// Runs before a frame, on the GPU thread.
        ///
        /// #### Parameters
        ///
        /// - `timeSeconds`: seconds since the view started drawing
        void frame(float timeSeconds);
    }

    private static final class SceneRendererAdapter implements Renderer {
        SceneView view;
        private final SceneRenderer renderer = new SceneRenderer();
        private long start = -1;

        @Override
        public void onInit(GraphicsDevice device) {
            start = System.currentTimeMillis();
        }

        @Override
        public void onResize(GraphicsDevice device, int width, int height) {
            renderer.setSize(device, width, height);
        }

        @Override
        public void onFrame(GraphicsDevice device) {
            if (start < 0) {
                start = System.currentTimeMillis();
            }
            view.frame(device, renderer, (System.currentTimeMillis() - start) / 1000f);
        }

        @Override
        public void onDispose(GraphicsDevice device) {
            start = -1;
            renderer.dispose(device);
            if (device != null) {
                // a lost context has nothing left to free
                BufferGeometry.deviceDisposed(device);
            }
        }
    }
}
