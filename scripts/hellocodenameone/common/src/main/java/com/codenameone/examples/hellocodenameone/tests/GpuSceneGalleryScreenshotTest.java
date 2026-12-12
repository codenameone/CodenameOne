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

import com.codename1.gpu.PostProcess;
import com.codename1.gpu.scene.AmbientLight;
import com.codename1.gpu.scene.BoxGeometry;
import com.codename1.gpu.scene.BufferGeometry;
import com.codename1.gpu.scene.CapsuleGeometry;
import com.codename1.gpu.scene.ConeGeometry;
import com.codename1.gpu.scene.CylinderGeometry;
import com.codename1.gpu.scene.DirectionalLight;
import com.codename1.gpu.scene.DodecahedronGeometry;
import com.codename1.gpu.scene.FogExp2;
import com.codename1.gpu.scene.HemisphereLight;
import com.codename1.gpu.scene.IcosahedronGeometry;
import com.codename1.gpu.scene.InstancedMesh;
import com.codename1.gpu.scene.MeshNode;
import com.codename1.gpu.scene.MeshStandardMaterial;
import com.codename1.gpu.scene.Object3D;
import com.codename1.gpu.scene.OctahedronGeometry;
import com.codename1.gpu.scene.PerspectiveCamera;
import com.codename1.gpu.scene.PlaneGeometry;
import com.codename1.gpu.scene.Points;
import com.codename1.gpu.scene.PointsMaterial;
import com.codename1.gpu.scene.Scene;
import com.codename1.gpu.scene.SceneView;
import com.codename1.gpu.scene.SphereGeometry;
import com.codename1.gpu.scene.TorusGeometry;
import com.codename1.gpu.scene.TorusKnotGeometry;
import com.codename1.ui.Form;
import java.util.concurrent.atomic.AtomicInteger;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.UITimer;

/// The three.js-shaped scene layer (com.codename1.gpu.scene) end to end, written
/// the way a three.js demo is: a PBR torus knot on a shadowed floor, a ring of
/// the stock geometries, an instanced spiral, a point star field, fog, a
/// hemisphere plus a shadow-casting sun, and bloom on the emissive parts.
/// Nothing animates, so the capture is deterministic.
public class GpuSceneGalleryScreenshotTest extends BaseTest {
    // cn1ss-skip: macos, watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    private SceneView view;
    private final AtomicInteger frames = new AtomicInteger();

    @Override
    public boolean runTest() {
        Form form = createForm("three.js Scene", new BorderLayout(), "GpuSceneGallery");
        view = new SceneView(buildScene(), camera());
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

    private PerspectiveCamera camera;

    private PerspectiveCamera camera() {
        return camera;
    }

    private Scene buildScene() {
        Scene scene = new Scene();
        scene.background = 0x0b1020;
        scene.fog = new FogExp2(0x0b1020, 0.045f);
        scene.postProcessing = new PostProcess().setBloom(0.75f, 0.9f).setVignette(0.25f);

        camera = new PerspectiveCamera(50, 0, 0.1f, 200);
        camera.position.set(0, 4.2f, 9.5f);
        camera.lookAt(0, 0.6f, 0);

        MeshStandardMaterial floorMat = new MeshStandardMaterial(0x1c2233);
        floorMat.roughness = 0.85f;
        MeshNode floor = new MeshNode(new PlaneGeometry(40, 40), floorMat);
        floor.rotation.x = -(float) Math.PI / 2;
        floor.receiveShadow = true;
        scene.add(floor);

        MeshStandardMaterial gold = new MeshStandardMaterial(0xffc34d);
        gold.metalness = 0.9f;
        gold.roughness = 0.25f;
        MeshNode knot = new MeshNode(new TorusKnotGeometry(0.9f, 0.3f, 160, 20), gold);
        knot.position.y = 1.8f;
        knot.rotation.set(0.4f, 0.6f, 0);
        knot.castShadow = true;
        scene.add(knot);

        BufferGeometry[] shapes = {
            new BoxGeometry(0.9f, 0.9f, 0.9f), new SphereGeometry(0.55f, 32, 16),
            new ConeGeometry(0.5f, 1.1f, 32), new CylinderGeometry(0.4f, 0.4f, 1f, 32),
            new TorusGeometry(0.45f, 0.17f, 16, 48), new OctahedronGeometry(0.6f),
            new DodecahedronGeometry(0.6f), new CapsuleGeometry(0.3f, 0.6f, 8, 16),
            new IcosahedronGeometry(0.6f)
        };
        int[] colors = {0xff5a5f, 0x3fa7ff, 0x5ce1a3, 0xb48cff, 0xff9f43, 0x48dbfb, 0xfeca57, 0xff6bcb, 0x1dd1a1};
        Object3D ring = new Object3D();
        for (int i = 0; i < shapes.length; i++) {
            MeshStandardMaterial m = new MeshStandardMaterial(colors[i]);
            m.roughness = 0.35f + 0.05f * (i % 3);
            m.metalness = i % 2 == 0 ? 0.1f : 0.5f;
            MeshNode n = new MeshNode(shapes[i], m);
            double a = i * 2 * Math.PI / shapes.length;
            n.position.set((float) Math.cos(a) * 3.6f, 0.6f, (float) Math.sin(a) * 3.6f);
            n.rotation.set(0.3f * i, 0.5f * i, 0);
            n.castShadow = true;
            ring.add(n);
        }
        scene.add(ring);

        // A spiral of small emissive cubes: one InstancedMesh, one draw.
        MeshStandardMaterial glow = new MeshStandardMaterial(0x203050);
        glow.emissive = 0x66ccff;
        int count = 120;
        InstancedMesh spiral = new InstancedMesh(new BoxGeometry(0.12f, 0.12f, 0.12f), glow, count);
        Object3D dummy = new Object3D();
        for (int i = 0; i < count; i++) {
            double a = i * 0.32;
            float r = 1.4f + i * 0.006f;
            dummy.position.set((float) Math.cos(a) * r, 0.15f + i * 0.03f, (float) Math.sin(a) * r);
            dummy.rotation.set((float) a, (float) a * 0.5f, 0);
            dummy.updateMatrix();
            spiral.setMatrixAt(i, dummy.getMatrix());
            spiral.setColorAt(i, i % 2 == 0 ? 0x66ccff : 0xff88dd);
        }
        scene.add(spiral);

        // A star field from a fixed seed so every capture matches.
        int stars = 600;
        float[] xyz = new float[stars * 3];
        long seed = 42;
        for (int i = 0; i < xyz.length; i += 3) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L);
            float u = ((seed >>> 33) & 0xffff) / 65535f;
            seed = (seed * 6364136223846793005L + 1442695040888963407L);
            float v = ((seed >>> 33) & 0xffff) / 65535f;
            double theta = u * 2 * Math.PI;
            float y = 2f + v * 18f;
            xyz[i] = (float) Math.cos(theta) * 30f;
            xyz[i + 1] = y;
            xyz[i + 2] = (float) Math.sin(theta) * 30f;
        }
        PointsMaterial starMat = new PointsMaterial(0xdde6ff);
        starMat.size = 2f;
        scene.add(new Points(new BufferGeometry().setPositions(xyz), starMat));

        scene.add(new HemisphereLight(0x9fc3ff, 0x202030, 0.55f));
        scene.add(new AmbientLight(0xffffff, 0.08f));
        DirectionalLight sun = new DirectionalLight(0xfff1dd, 1.6f);
        sun.position.set(5, 9, 4);
        sun.castShadow = true;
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
