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

import com.codename1.util.Base64;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class GLTFLoaderSceneTest {
    private static void putFloat(byte[] b, int p, float f) {
        int bits = Float.floatToIntBits(f);
        for (int i = 0; i < 4; i++) {
            b[p + i] = (byte) ((bits >> (8 * i)) & 0xff);
        }
    }

    /// A triangle on node "body", child of node "root", a one second clip
    /// "Slide" moving "body" from x = 0 to x = 2, and clips "Three" and "Six"
    /// holding it at x = 3 and x = 6.
    private static byte[] model() {
        byte[] buf = new byte[124];
        float[] pos = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        for (int i = 0; i < 9; i++) {
            putFloat(buf, i * 4, pos[i]);
        }
        buf[36] = 0;
        buf[38] = 1;
        buf[40] = 2;
        putFloat(buf, 44, 0f);
        putFloat(buf, 48, 1f);
        float[] vals = {0, 0, 0, 2, 0, 0};
        for (int i = 0; i < 6; i++) {
            putFloat(buf, 52 + i * 4, vals[i]);
            putFloat(buf, 76 + i * 4, i % 3 == 0 ? 3f : 0f);
            putFloat(buf, 100 + i * 4, i % 3 == 0 ? 6f : 0f);
        }
        String uri = "data:application/octet-stream;base64," + Base64.encodeNoNewline(buf);
        String json = "{\"asset\":{\"version\":\"2.0\"},"
                + "\"buffers\":[{\"byteLength\":124,\"uri\":\"" + uri + "\"}],"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36},"
                + "{\"buffer\":0,\"byteOffset\":36,\"byteLength\":6},"
                + "{\"buffer\":0,\"byteOffset\":44,\"byteLength\":8},"
                + "{\"buffer\":0,\"byteOffset\":52,\"byteLength\":24},"
                + "{\"buffer\":0,\"byteOffset\":76,\"byteLength\":24},"
                + "{\"buffer\":0,\"byteOffset\":100,\"byteLength\":24}],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"},"
                + "{\"bufferView\":2,\"componentType\":5126,\"count\":2,\"type\":\"SCALAR\",\"min\":[0],\"max\":[1]},"
                + "{\"bufferView\":3,\"componentType\":5126,\"count\":2,\"type\":\"VEC3\"},"
                + "{\"bufferView\":4,\"componentType\":5126,\"count\":2,\"type\":\"VEC3\"},"
                + "{\"bufferView\":5,\"componentType\":5126,\"count\":2,\"type\":\"VEC3\"}],"
                + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,0,0,1],"
                + "\"metallicFactor\":0.5,\"roughnessFactor\":0.25}}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1,\"material\":0}]}],"
                + "\"nodes\":[{\"name\":\"root\",\"children\":[1]},{\"name\":\"body\",\"mesh\":0}],"
                + "\"scenes\":[{\"nodes\":[0]}],\"scene\":0,"
                + "\"animations\":[{\"name\":\"Slide\",\"samplers\":[{\"input\":2,\"output\":3}],"
                + "\"channels\":[{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"translation\"}}]},"
                + "{\"name\":\"Three\",\"samplers\":[{\"input\":2,\"output\":4}],"
                + "\"channels\":[{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"translation\"}}]},"
                + "{\"name\":\"Six\",\"samplers\":[{\"input\":2,\"output\":5}],"
                + "\"channels\":[{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"translation\"}}]}]}";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void buildsTreeMaterialsAndClips() {
        GLTFLoader.Result r = GLTFLoader.parse(model());
        Object3D body = r.scene.getObjectByName("body");
        assertNotNull(body);
        assertEquals("root", body.getParent().name);
        assertEquals(1, body.getChildren().size());
        MeshNode mesh = (MeshNode) body.getChildren().get(0);
        assertEquals(3, mesh.geometry.getVertexCount());
        MeshStandardMaterial m = (MeshStandardMaterial) mesh.material;
        assertEquals(0xff0000, m.color);
        assertEquals(0.5f, m.metalness, 1e-6f);
        assertEquals(0.25f, m.roughness, 1e-6f);
        assertEquals(3, r.animations.size());
        assertEquals("Slide", r.animations.get(0).getName());
        assertEquals(1f, r.animations.get(0).getDuration(), 1e-6f);
    }

    @Test
    void mixerSamplesAndLoops() {
        GLTFLoader.Result r = GLTFLoader.parse(model());
        AnimationMixer mixer = new AnimationMixer(r.scene);
        AnimationAction a = mixer.clipAction(AnimationClip.findByName(r.animations, "Slide"));
        assertSame(a, mixer.clipAction(r.animations.get(0)));
        a.play();
        mixer.update(0.25f);
        Object3D body = r.scene.getObjectByName("body");
        assertEquals(0.5f, body.position.x, 1e-4f);
        mixer.update(1f);
        assertEquals(0.5f, body.position.x, 1e-4f);
        a.stop();
        a.clampWhenFinished = true;
        a.setLoop(AnimationAction.LOOP_ONCE, 0).play();
        mixer.update(5f);
        assertEquals(2f, body.position.x, 1e-4f);
    }

    private static AnimationAction action(GLTFLoader.Result r, AnimationMixer m, String name) {
        return m.clipAction(AnimationClip.findByName(r.animations, name));
    }

    @Test
    void threeEqualWeightsAverage() {
        GLTFLoader.Result r = GLTFLoader.parse(model());
        AnimationMixer mixer = new AnimationMixer(r.scene);
        action(r, mixer, "Slide").play();
        action(r, mixer, "Three").play();
        action(r, mixer, "Six").play();
        mixer.update(0.5f);
        // Slide is at x = 1: (1 + 3 + 6) / 3
        assertEquals(10f / 3f, r.scene.getObjectByName("body").position.x, 1e-4f);
    }

    @Test
    void loneFadeInStartsFromTheRestPose() {
        GLTFLoader.Result r = GLTFLoader.parse(model());
        AnimationMixer mixer = new AnimationMixer(r.scene);
        AnimationAction three = action(r, mixer, "Three");
        three.weight = 0.5f;
        three.play().fadeIn(1f);
        mixer.update(0.5f);
        // rest x = 0, effective weight 0.5 * 0.5
        assertEquals(0.75f, r.scene.getObjectByName("body").position.x, 1e-4f);
        mixer.update(1f);
        assertEquals(1.5f, r.scene.getObjectByName("body").position.x, 1e-4f);
    }

    @Test
    void repetitionsFinishTheAction() {
        GLTFLoader.Result r = GLTFLoader.parse(model());
        AnimationMixer mixer = new AnimationMixer(r.scene);
        AnimationAction slide = action(r, mixer, "Slide").setLoop(AnimationAction.LOOP_REPEAT, 2);
        slide.clampWhenFinished = true;
        slide.play();
        mixer.update(1.5f);
        assertEquals(1f, r.scene.getObjectByName("body").position.x, 1e-4f);
        mixer.update(1f);
        assertEquals(2f, r.scene.getObjectByName("body").position.x, 1e-4f);
        slide.clampWhenFinished = false;
        slide.reset().play();
        mixer.update(3f);
        assertFalse(slide.isRunning());
    }

    @Test
    void lookAtUsesWorldSpaceUnderAParent() {
        Group parent = new Group();
        parent.position.set(10f, 0f, 0f);
        parent.rotation.y = (float) Math.PI / 2;
        PerspectiveCamera cam = new PerspectiveCamera(50);
        parent.add(cam);
        cam.lookAt(10f, 0f, -5f);
        parent.updateMatrixWorld();
        float[] m = cam.getMatrixWorld();
        // a camera looks down its -Z: world forward is -(column 2)
        assertEquals(0f, -m[8], 1e-4f);
        assertEquals(0f, -m[9], 1e-4f);
        assertEquals(-1f, -m[10], 1e-4f);
    }

    @Test
    void skinnedMeshFollowsItsBones() throws Exception {
        GLTFLoader.Result gltf = GLTFLoader.parse(com.codename1.gaming.AnimatedModelTest.armGltf());
        final SkinnedMesh[] found = new SkinnedMesh[1];
        gltf.scene.traverse(o -> {
            if (o instanceof SkinnedMesh) {
                found[0] = (SkinnedMesh) o;
            }
        });
        SkinnedMesh body = found[0];
        assertNotNull(body);
        assertEquals(2, body.skeleton.bones.size());
        assertEquals("arm", body.skeleton.bones.get(1).name);
        gltf.scene.updateMatrixWorld();
        body.skin();
        float[] p = body.renderGeometry().getPositions();
        assertEquals(1f, p[3], 1e-5f);
        assertEquals(1f, p[4], 1e-5f);

        AnimationMixer mixer = new AnimationMixer(gltf.scene);
        AnimationAction bend = mixer.clipAction(AnimationClip.findByName(gltf.animations, "Bend"));
        bend.setLoop(AnimationAction.LOOP_ONCE);
        bend.clampWhenFinished = true;
        bend.play();
        mixer.update(1f);
        gltf.scene.updateMatrixWorld();
        body.skin();
        p = body.renderGeometry().getPositions();
        float[][] expected = {{0, 1, 0}, {0, 2, 0}, {-1, 1, 0}};
        for (int v = 0; v < 3; v++) {
            for (int c = 0; c < 3; c++) {
                assertEquals(expected[v][c], p[v * 3 + c], 1e-4f, "vertex " + v + " axis " + c);
            }
        }
        assertEquals(1f, body.geometry.getPositions()[3], 1e-5f,
                "the shared source geometry stays in the bind pose");
        assertNotSame(body.geometry, body.renderGeometry());
        float[] n = body.renderGeometry().getNormals();
        assertEquals(1f, (float) Math.sqrt(n[3] * n[3] + n[4] * n[4] + n[5] * n[5]), 1e-4f);
        body.pose();
        assertEquals(1f, body.renderGeometry().getPositions()[3], 1e-5f);
    }
}
