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
import com.codename1.gpu.EnvironmentMaps;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.PrimitiveType;
import com.codename1.gpu.Texture;
import com.codename1.ui.Image;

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
    // the six planes of the camera's view, a, b, c, d each, inside positive
    private final float[] planes = new float[24];
    private SceneCamera frameCamera;
    private MeshNode sky;
    private Image skyImage;
    private Image bakedImage;
    private float bakedIntensity;
    private Texture bakedMap;
    private Environment bakedInto;
    // the map the user had on bakedInto before the bake replaced it
    private Texture userMap;
    private Camera frameEngineCamera;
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
        BufferGeometry.releaseRetired(device);
        scene.updateMatrixWorld();
        if (camera.getParent() == null) {
            camera.updateMatrixWorld();
        }
        Camera engineCamera = camera.toEngineCamera((float) width / height);
        frustum(engineCamera.getViewProjection());
        frameEngineCamera = engineCamera;
        collect(scene, camera);
        sortByRenderOrder(opaque);
        boolean shadows = configureLights(device, scene);
        device.setTime(timeSeconds);
        // the camera first: setCamera marks the shadow map stale, so setting it
        // after the pass would hide this frame's shadows
        device.setCamera(engineCamera);
        if (shadows && device.beginShadowPass(light)) {
            for (int i = 0; i < opaque.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                MeshNode m = opaque.get(i);
                if (m.castShadow) {
                    draw(device, m);
                }
            }
            // a blended material at full opacity still casts; a partly
            // transparent one does not (no fractional shadows)
            for (int i = 0; i < blended.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                MeshNode m = blended.get(i);
                if (m.castShadow && m.material.opacity >= 1f && !m.material.additive) {
                    draw(device, m);
                }
            }
            device.endShadowPass();
        }
        boolean post = scene.postProcessing != null
                && device.beginPostProcess(scene.postProcessing, width, height);
        device.clear(0xff000000 | (scene.background & 0xffffff), true, true);
        drawBackground(device, scene, camera, engineCamera);
        for (int i = 0; i < opaque.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            draw(device, opaque.get(i));
        }
        sortBackToFront(engineCamera);
        sortByRenderOrder(blended);
        for (int i = 0; i < blended.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            draw(device, blended.get(i));
        }
        if (post) {
            device.endPostProcess(timeSeconds);
        }
    }

    private void draw(GraphicsDevice device, MeshNode m) {
        BufferGeometry g = m.renderGeometry();
        PrimitiveType type = m.primitiveType();
        if (m.material.wireframe && type == PrimitiveType.TRIANGLES) {
            g = g.wireframe();
            type = PrimitiveType.LINES;
        }
        g.setPrimitiveType(type);
        m.material.prepare(device);
        m.material.beforeDraw(frameCamera, frameEngineCamera, light);
        Material em = m.material.toEngineMaterial();
        em.setCastShadows(m.castShadow);
        em.setReceiveShadows(m.receiveShadow);
        if (m instanceof InstancedMesh) {
            InstancedMesh im = (InstancedMesh) m;
            float[] world = im.worldMatrices();
            device.drawInstanced(g.toMesh(device), em, world, im.getColors(),
                    Math.min(im.count, world.length / 16));
        } else {
            device.draw(g.toMesh(device), em, m.renderMatrix(frameCamera));
        }
    }

    // One visitor for every frame; it reads the frame's camera from
    // frameCamera, so collecting allocates nothing.
    private final Object3D.Visitor collector = new Object3D.Visitor() {
        @Override
        public void visit(Object3D o) {
            SceneCamera camera = frameCamera;
            o.beforeRender(camera);
            if (o instanceof MeshNode) {
                MeshNode m = (MeshNode) o;
                if (m.geometry != null && m.material != null && m.material.visible
                        && m.geometry.getVertexCount() > 0 && m.geometry.hasFaces()
                        && camera.layers.test(m.layers)
                        && (!m.frustumCulled || m instanceof InstancedMesh || inFrustum(m, camera))) {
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
    };

    private void collect(Scene scene, final SceneCamera camera) {
        opaque.clear();
        blended.clear();
        lights.clear();
        frameCamera = camera;
        scene.traverseVisible(collector);
    }

    /// Maps the scene's lights onto the engine: the brightest directional
    /// light is the main light (the one that casts shadows), ambient lights
    /// sum into its ambient term, a hemisphere light becomes the environment
    /// hemisphere, and point, spot and further directional lights become the
    /// environment's local lights, up to `Environment.MAX_LOCAL_LIGHTS`,
    /// brightest first.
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
            } else if (l instanceof DirectionalLight && (key == null || l.intensity > key.intensity)) {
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
            Vector3 target = ((DirectionalLight) key).target;
            tx = target.x;
            ty = target.y;
            tz = target.z;
            light.setDirection(tx - tmp.x, ty - tmp.y, tz - tmp.z);
            light.setColor(key.scaledColor());
            if (key.castShadow) {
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
        applyEnvironmentImage(device, scene, env);
        addLocalLights(env, key);
        device.setEnvironment(env);
        return shadows;
    }

    // scene.environmentImage is baked once per image and set on whichever
    // environment the frame uses; a bake costs tens of milliseconds
    private void applyEnvironmentImage(GraphicsDevice device, Scene scene, Environment env) {
        Image img = scene.environmentImage;
        if (img == null) {
            if (bakedMap != null) {
                restoreUserMap();
                device.dispose(bakedMap);
                bakedMap = null;
                bakedImage = null;
            }
            return;
        }
        if (img != bakedImage || Float.floatToIntBits(bakedIntensity) != Float.floatToIntBits(scene.environmentIntensity)) { // NOPMD CompareObjectsWithEquals - identity is the intent
            Texture old = bakedMap;
            bakedMap = EnvironmentMaps.fromImage(device, img, scene.environmentIntensity);
            bakedImage = img;
            bakedIntensity = scene.environmentIntensity;
            if (old != null) {
                // nothing may keep pointing at the freed map
                if (bakedInto != null && bakedInto.getEnvironmentMap() == old) { // NOPMD CompareObjectsWithEquals - identity is the intent
                    bakedInto.setEnvironmentMap(bakedMap);
                }
                device.dispose(old);
            }
        }
        if (env != bakedInto) { // NOPMD CompareObjectsWithEquals - identity is the intent
            restoreUserMap();
            userMap = env.getEnvironmentMap();
            bakedInto = env;
        }
        if (env.getEnvironmentMap() != bakedMap) { // NOPMD CompareObjectsWithEquals - identity is the intent
            env.setEnvironmentMap(bakedMap);
        }
    }

    /// Frees what the renderer holds on a device and gives a baked environment
    /// its own map back; called when the view's device goes away.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device going away
    public void dispose(GraphicsDevice device) {
        restoreUserMap();
        if (bakedMap != null) {
            // null when the context was already lost; the cache is dropped
            // either way so the next device bakes its own
            if (device != null) {
                device.dispose(bakedMap);
            }
            bakedMap = null;
            bakedImage = null;
        }
    }

    // gives the environment the bake took over its own map back
    private void restoreUserMap() {
        if (bakedInto != null && bakedInto.getEnvironmentMap() == bakedMap) { // NOPMD CompareObjectsWithEquals - identity is the intent
            bakedInto.setEnvironmentMap(userMap);
        }
        bakedInto = null;
        userMap = null;
    }

    // An inward facing sphere around the camera, textured by the panorama in
    // the layout EnvironmentMaps reads, drawn first without depth.
    private void drawBackground(GraphicsDevice device, Scene scene, SceneCamera camera, Camera engineCamera) {
        Image img = scene.backgroundImage;
        if (img == null) {
            return;
        }
        if (sky == null) {
            BufferGeometry g = new BufferGeometry().fromSurface(48, 24, (u, v, out) -> {
                double phi = 2 * Math.PI * (u - 0.5);
                double theta = Math.PI * v;
                double st = Math.sin(theta);
                out[0] = (float) (Math.cos(phi) * st);
                out[1] = (float) Math.cos(theta);
                out[2] = (float) (Math.sin(phi) * st);
                out[3] = -out[0];
                out[4] = -out[1];
                out[5] = -out[2];
            });
            MeshBasicMaterial m = new MeshBasicMaterial();
            m.side = SceneMaterial.DOUBLE_SIDE;
            m.depthTest = false;
            m.depthWrite = false;
            m.fog = false;
            sky = new MeshNode(g, m);
            sky.frustumCulled = false;
        }
        SceneMaterial m = sky.material;
        if (img != skyImage) { // NOPMD CompareObjectsWithEquals - identity is the intent
            m.mapImage = img;
            skyImage = img;
        }
        int c = Math.max(0, Math.min(255, (int) (scene.backgroundIntensity * 255f + 0.5f)));
        m.color = (c << 16) | (c << 8) | c;
        float[] eye = camera.getMatrixWorld();
        sky.position.set(eye[12], eye[13], eye[14]);
        // halfway to the far plane: inside the frustum for any camera whose
        // near plane is below half its far plane, which covers real scenes; a
        // near/far pair closer than that is not supported for the panorama
        float r = engineCamera.getFar() * 0.5f;
        sky.scale.set(r, r, r);
        sky.updateMatrixWorld();
        draw(device, sky);
    }

    private void addLocalLights(Environment env, SceneLight key) {
        env.clearLocalLights();
        // brightest first: a selection, since there are only a few
        // counted by what the environment accepted: a rejected candidate (a
        // spotlight at its own target) is marked tried but takes no slot
        while (env.getLocalLightCount() < Environment.MAX_LOCAL_LIGHTS) {
            SceneLight best = null;
            for (int i = 0; i < lights.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                SceneLight l = lights.get(i);
                boolean local = l instanceof PointLight || l instanceof DirectionalLight;
                if (local && l != key && !l.localLightAdded && l.intensity > 0f // NOPMD CompareObjectsWithEquals - identity is the intent
                        && acceptable(l)
                        && (best == null || l.intensity > best.intensity)) {
                    best = l;
                }
            }
            if (best == null) {
                break;
            }
            best.localLightAdded = true;
            addLocalLight(env, best);
        }
        for (int i = 0; i < lights.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            lights.get(i).localLightAdded = false;
        }
    }

    // what the environment would reject, ruled out before ranking: a
    // spotlight at its own target, a directional light at its target
    private boolean acceptable(SceneLight l) {
        Vector3 t;
        if (l instanceof SpotLight) {
            t = ((SpotLight) l).target;
        } else if (l instanceof DirectionalLight) {
            t = ((DirectionalLight) l).target;
        } else {
            return true;
        }
        l.getWorldPosition(tmp);
        float dx = tmp.x - t.x;
        float dy = tmp.y - t.y;
        float dz = tmp.z - t.z;
        return dx * dx + dy * dy + dz * dz > 0f;
    }

    private void addLocalLight(Environment env, SceneLight l) {
        l.getWorldPosition(tmp);
        if (l instanceof DirectionalLight) {
            // a light far away along its direction, with no falloff
            Vector3 t = ((DirectionalLight) l).target;
            float dx = tmp.x - t.x;
            float dy = tmp.y - t.y;
            float dz = tmp.z - t.z;
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len == 0f) {
                return;
            }
            float k = 10000f / len;
            env.addPointLight(t.x + dx * k, t.y + dy * k, t.z + dz * k, l.color, l.intensity, 0f, 0f);
        } else if (l instanceof SpotLight) {
            SpotLight s = (SpotLight) l;
            float outer = Math.min(s.angle, (float) (Math.PI / 2));
            env.addSpotLight(tmp.x, tmp.y, tmp.z, s.target.x - tmp.x, s.target.y - tmp.y, s.target.z - tmp.z,
                    s.color, s.intensity, s.distance, s.decay, outer, outer * (1f - s.penumbra));
        } else {
            PointLight p = (PointLight) l;
            env.addPointLight(tmp.x, tmp.y, tmp.z, p.color, p.intensity, p.distance, p.decay);
        }
    }

    // Gribb and Hartmann: each plane is a sum or difference of the matrix rows.
    private void frustum(float[] m) {
        for (int p = 0; p < 6; p++) {
            int row = p / 2;
            float sign = p % 2 == 0 ? 1f : -1f;
            float a = m[3] + sign * m[row];
            float b = m[7] + sign * m[4 + row];
            float c = m[11] + sign * m[8 + row];
            float d = m[15] + sign * m[12 + row];
            float l = (float) Math.sqrt(a * a + b * b + c * c);
            if (l == 0f) {
                l = 1f;
            }
            planes[p * 4] = a / l;
            planes[p * 4 + 1] = b / l;
            planes[p * 4 + 2] = c / l;
            planes[p * 4 + 3] = d / l;
        }
    }

    private boolean inFrustum(MeshNode node, SceneCamera camera) {
        // the posed geometry of a skinned mesh, not its bind pose
        BufferGeometry g = node.renderGeometry();
        Vector3 c = g.getBoundingSphereCenter();
        float[] m = node.renderMatrix(camera);
        float x = m[0] * c.x + m[4] * c.y + m[8] * c.z + m[12];
        float y = m[1] * c.x + m[5] * c.y + m[9] * c.z + m[13];
        float z = m[2] * c.x + m[6] * c.y + m[10] * c.z + m[14];
        float sx = m[0] * m[0] + m[1] * m[1] + m[2] * m[2];
        float sy = m[4] * m[4] + m[5] * m[5] + m[6] * m[6];
        float sz = m[8] * m[8] + m[9] * m[9] + m[10] * m[10];
        // sqrt of the summed column lengths bounds the largest stretch of any
        // direction, so a sheared transform (non-uniform parent scale under a
        // rotated child) is never culled while partly visible
        float r = g.getBoundingSphereRadius() * (float) Math.sqrt(sx + sy + sz);
        for (int p = 0; p < 24; p += 4) {
            if (planes[p] * x + planes[p + 1] * y + planes[p + 2] * z + planes[p + 3] < -r) {
                return false;
            }
        }
        return true;
    }

    // stable, so the back to front order of equal render orders survives
    private static void sortByRenderOrder(List<MeshNode> list) {
        int n = list.size();
        for (int i = 1; i < n; i++) {
            MeshNode v = list.get(i);
            int j = i;
            while (j > 0 && list.get(j - 1).renderOrder > v.renderOrder) {
                list.set(j, list.get(j - 1));
                j--;
            }
            list.set(j, v);
        }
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
            float[] m = blended.get(i).renderMatrix(frameCamera);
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
