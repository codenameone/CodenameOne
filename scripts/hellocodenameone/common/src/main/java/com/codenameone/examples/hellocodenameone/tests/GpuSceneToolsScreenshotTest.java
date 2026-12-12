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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.gpu.scene.AxesHelper;
import com.codename1.gpu.scene.DirectionalLight;
import com.codename1.gpu.scene.ExtrudeGeometry;
import com.codename1.gpu.scene.GridHelper;
import com.codename1.gpu.scene.HemisphereLight;
import com.codename1.gpu.scene.MeshNode;
import com.codename1.gpu.scene.MeshStandardMaterial;
import com.codename1.gpu.scene.MeshToonMaterial;
import com.codename1.gpu.scene.PerspectiveCamera;
import com.codename1.gpu.scene.Scene;
import com.codename1.gpu.scene.SceneView;
import com.codename1.gpu.scene.Shape;
import com.codename1.gpu.scene.SphereGeometry;
import com.codename1.gpu.scene.TorusKnotGeometry;
import com.codename1.gpu.scene.TransformControls;
import com.codename1.ui.Form;
import java.util.concurrent.atomic.AtomicInteger;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.UITimer;

/// The later three.js parity phases in one frame: an equirectangular sky as
/// `scene.background` and `scene.environment`, an extruded `Shape`, a toon
/// material, `GridHelper` and `AxesHelper`, and a `TransformControls` gizmo
/// attached to the selected object. Nothing animates.
public class GpuSceneToolsScreenshotTest extends BaseTest {
    // cn1ss-skip: macos, watchos -- captures nothing on these ports (the guard below).
    private SceneView view;
    private final AtomicInteger frames = new AtomicInteger();

    @Override
    public boolean runTest() {
        Form form = createForm("three.js Tools", new BorderLayout(), "GpuSceneTools");
        PerspectiveCamera camera = new PerspectiveCamera(50, 0, 0.1f, 100);
        camera.position.set(1.5f, 5.5f, 11f);
        camera.lookAt(0, 0.6f, 0);
        Scene scene = buildScene(camera);
        view = new SceneView(scene, camera);
        view.setContinuous(false);
        view.setAnimationLoop(new SceneView.AnimationLoop() {
            public void frame(float timeSeconds) {
                frames.incrementAndGet();
            }
        });
        if (!view.isSupported()) {
            done();
            return true;
        }
        form.add(BorderLayout.CENTER, view);
        form.show();
        return true;
    }

    private static Image sky() {
        Image img = Image.createImage(256, 128, 0xff000000);
        Graphics g = img.getGraphics();
        g.fillLinearGradient(0x2b5c9e, 0xcfe3f5, 0, 0, 256, 64, false);
        g.fillLinearGradient(0x8a7a62, 0x3a3328, 0, 64, 256, 64, false);
        return img;
    }

    private static Scene buildScene(PerspectiveCamera camera) {
        Scene scene = new Scene();
        Image sky = sky();
        scene.backgroundImage = sky;
        scene.environmentImage = sky;

        scene.add(new GridHelper(10, 10));
        scene.add(new AxesHelper(2));

        // A star outline, extruded.
        Shape star = new Shape();
        for (int i = 0; i < 10; i++) {
            double a = Math.PI / 2 + i * Math.PI / 5;
            float r = i % 2 == 0 ? 1f : 0.45f;
            float x = (float) Math.cos(a) * r;
            float y = (float) Math.sin(a) * r;
            if (i == 0) {
                star.moveTo(x, y);
            } else {
                star.lineTo(x, y);
            }
        }
        MeshStandardMaterial red = new MeshStandardMaterial(0xe8453c);
        red.metalness = 0.3f;
        red.roughness = 0.4f;
        MeshNode starMesh = new MeshNode(new ExtrudeGeometry(star, 0.35f), red);
        starMesh.position.set(-1.8f, 1.1f, 0);
        starMesh.rotation.y = 0.5f;
        scene.add(starMesh);

        MeshNode toon = new MeshNode(new TorusKnotGeometry(0.55f, 0.18f, 128, 16), new MeshToonMaterial(0x4fc36b));
        toon.position.set(1.8f, 1f, -0.4f);
        scene.add(toon);

        MeshStandardMaterial chrome = new MeshStandardMaterial(0xffffff);
        chrome.metalness = 1f;
        chrome.roughness = 0.1f;
        MeshNode ball = new MeshNode(new SphereGeometry(0.6f, 48, 24), chrome);
        ball.position.set(0, 0.6f, 1.4f);
        scene.add(ball);

        TransformControls gizmo = new TransformControls(camera);
        gizmo.attach(ball);
        scene.add(gizmo.getHelper());

        scene.add(new HemisphereLight(0xcfe3f5, 0x3a3328, 0.6f));
        DirectionalLight sun = new DirectionalLight(0xffffff, 1.4f);
        sun.position.set(4, 8, 3);
        scene.add(sun);
        return scene;
    }

    @Override
    public boolean shouldTakeScreenshot() {
        return com.codename1.ui.CN.isGpuSupported();
    }

    /// Render a fresh frame before the capture, as Gpu3DCubeScreenshotTest does.
    @Override
    protected void registerReadyCallback(final Form parent, final Runnable run) {
        // A fixed delay is not enough here: the first frame compiles every
        // material's shaders and bakes the environment, which a software GL
        // (the AOSP emulator image) takes seconds over. Wait until a second
        // frame has started after the request -- the first is then complete --
        // and give up after about eight seconds.
        UITimer.timer(1000, false, parent, new Runnable() {
            public void run() {
                final int target = frames.get() + 2;
                final int[] polls = new int[1];
                final UITimer[] poll = new UITimer[1];
                if (view != null) {
                    view.requestRender();
                }
                poll[0] = UITimer.timer(200, true, parent, new Runnable() {
                    public void run() {
                        polls[0]++;
                        if (view == null || frames.get() >= target || polls[0] > 40) {
                            poll[0].cancel();
                            UITimer.timer(300, false, parent, run);
                            return;
                        }
                        view.requestRender();
                    }
                });
            }
        });
    }
}
