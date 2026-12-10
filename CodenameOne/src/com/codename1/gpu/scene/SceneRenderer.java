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
import com.codename1.gpu.Environment;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;

import java.util.ArrayList;
import java.util.List;

/// Draws a `Scene` through a camera onto a `GraphicsDevice`, as three.js
/// `WebGLRenderer.render(scene, camera)`. `SceneView` owns one; use it
/// directly only from your own `com.codename1.gpu.Renderer`.
///
/// Each frame it updates world matrices, gathers lights into the engine's
/// light and environment, renders the shadow map when a shadow casting
/// `DirectionalLight` exists, then draws opaque objects followed by blended
/// ones sorted back to front, inside the scene's post-processing.
public class SceneRenderer {
    private final Light light = new Light();
    private final Environment defaultEnvironment = new Environment();
    private final List<MeshNode> opaque = new ArrayList<MeshNode>();
    private final List<MeshNode> blended = new ArrayList<MeshNode>();
    private final List<SceneLight> lights = new ArrayList<SceneLight>();
    private final Vector3 tmp = new Vector3();
    private float[] depths = new float[16];
    private int width = 1;
    private int height = 1;

    /// Records the drawing surface's size.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device
    ///
    /// - `w`: width in pixels
    ///
    /// - `h`: height in pixels
    public void setSize(GraphicsDevice device, int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        device.setViewport(0, 0, width, height);
    }

    /// Draws one frame.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device, on the GPU thread
    ///
    /// - `scene`: what to draw
    ///
    /// - `camera`: the point of view
    ///
    /// - `timeSeconds`: animation time for shaders and post-processing
    public void render(GraphicsDevice device, Scene scene, SceneCamera camera, float timeSeconds) {
        scene.updateMatrixWorld();
        if (camera.getParent() == null) {
            camera.updateMatrixWorld();
        }
        collect(scene);
        Camera engineCamera = camera.toEngineCamera((float) width / height);
        boolean shadows = configureLights(device, scene);
        device.setTime(timeSeconds);
        if (shadows && device.beginShadowPass(light)) {
            for (int i = 0; i < opaque.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                MeshNode m = opaque.get(i);
                if (m.castShadow) {
                    draw(device, m);
                }
            }
            device.endShadowPass();
        }
        boolean post = scene.postProcessing != null
                && device.beginPostProcess(scene.postProcessing, width, height);
        device.clear(0xff000000 | (scene.background & 0xffffff), true, true);
        device.setCamera(engineCamera);
        for (int i = 0; i < opaque.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            draw(device, opaque.get(i));
        }
        sortBackToFront(engineCamera);
        for (int i = 0; i < blended.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            draw(device, blended.get(i));
        }
        if (post) {
            device.endPostProcess(timeSeconds);
        }
    }

    private void draw(GraphicsDevice device, MeshNode m) {
        m.geometry.setPrimitiveType(m.primitiveType());
        m.material.prepare(device);
        Material em = m.material.toEngineMaterial();
        em.setCastShadows(m.castShadow);
        em.setReceiveShadows(m.receiveShadow);
        if (m instanceof InstancedMesh) {
            InstancedMesh im = (InstancedMesh) m;
            float[] world = im.worldMatrices();
            device.drawInstanced(m.geometry.toMesh(), em, world, im.getColors(),
                    Math.min(im.count, world.length / 16));
        } else {
            device.draw(m.geometry.toMesh(), em, m.getMatrixWorld());
        }
    }

    private void collect(Scene scene) {
        opaque.clear();
        blended.clear();
        lights.clear();
        scene.traverseVisible(new Object3D.Visitor() {
            @Override
            public void visit(Object3D o) {
                if (o instanceof MeshNode) {
                    MeshNode m = (MeshNode) o;
                    if (m.geometry != null && m.material != null && m.material.visible
                            && m.geometry.getVertexCount() > 0) {
                        if (m.material.isBlended()) {
                            blended.add(m);
                        } else {
                            opaque.add(m);
                        }
                    }
                } else if (o instanceof SceneLight) {
                    lights.add((SceneLight) o);
                }
            }
        });
    }

    /// Maps the scene's lights onto the engine's one directional light, its
    /// ambient term and the environment hemisphere.
    private boolean configureLights(GraphicsDevice device, Scene scene) {
        int ar = 0;
        int ag = 0;
        int ab = 0;
        SceneLight key = null;
        HemisphereLight hemi = null;
        for (int i = 0; i < lights.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            SceneLight l = lights.get(i);
            if (l instanceof AmbientLight) {
                int c = l.scaledColor();
                ar += (c >> 16) & 0xff;
                ag += (c >> 8) & 0xff;
                ab += c & 0xff;
            } else if (l instanceof HemisphereLight) {
                hemi = (HemisphereLight) l;
            } else if (key == null || priority(l) > priority(key)) {
                key = l;
            }
        }
        light.setAmbientColor(0xff000000 | (Math.min(255, ar) << 16) | (Math.min(255, ag) << 8)
                | Math.min(255, ab));
        boolean shadows = false;
        if (key != null) {
            key.getWorldPosition(tmp);
            float tx = 0f;
            float ty = 0f;
            float tz = 0f;
            Vector3 target = key instanceof DirectionalLight ? ((DirectionalLight) key).target
                    : key instanceof SpotLight ? ((SpotLight) key).target : null;
            if (target != null) {
                tx = target.x;
                ty = target.y;
                tz = target.z;
            }
            light.setDirection(tx - tmp.x, ty - tmp.y, tz - tmp.z);
            light.setColor(key.scaledColor());
            if (key instanceof DirectionalLight && key.castShadow) {
                DirectionalLight d = (DirectionalLight) key;
                light.setShadows(true);
                light.setShadowMap(d.shadowMapSize, d.shadowExtent);
                light.setShadowCenter(tx, ty, tz);
                shadows = true;
            } else {
                light.setShadows(false);
            }
        } else {
            light.setColor(0xff000000);
            light.setShadows(false);
        }
        device.setLight(light);
        Environment env = scene.environment != null ? scene.environment : defaultEnvironment;
        if (hemi != null) {
            env.setHemisphere(hemi.scaledColor(), SceneLight.scale(hemi.groundColor, hemi.intensity));
        } else if (scene.environment == null) {
            env.clearHemisphere();
        }
        if (scene.fog != null) {
            env.setFog(0xff000000 | scene.fog.color, scene.fog.density, 0f);
        } else if (scene.environment == null) {
            env.setFog(0xff808080, 0f, 0f);
        }
        device.setEnvironment(env);
        return shadows;
    }

    private static int priority(SceneLight l) {
        // A directional light is the engine's native light; otherwise the
        // brightest point or spot light stands in for it.
        return l instanceof DirectionalLight ? 1000000 : Math.round(l.intensity * 1000);
    }

    private void sortBackToFront(Camera cam) {
        int n = blended.size();
        if (n < 2) {
            return;
        }
        if (depths.length < n) {
            depths = new float[n * 2];
        }
        float ex = cam.getEyeX();
        float ey = cam.getEyeY();
        float ez = cam.getEyeZ();
        for (int i = 0; i < n; i++) {
            float[] m = blended.get(i).getMatrixWorld();
            float dx = m[12] - ex;
            float dy = m[13] - ey;
            float dz = m[14] - ez;
            depths[i] = dx * dx + dy * dy + dz * dz;
        }
        for (int i = 1; i < n; i++) {
            for (int j = i; j > 0 && depths[j] > depths[j - 1]; j--) {
                float t = depths[j];
                depths[j] = depths[j - 1];
                depths[j - 1] = t;
                MeshNode tm = blended.get(j);
                blended.set(j, blended.get(j - 1));
                blended.set(j - 1, tm);
            }
        }
    }
}
