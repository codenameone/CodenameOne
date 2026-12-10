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

    /// A triangle on node "body", child of node "root", and a one second clip
    /// "Slide" moving "body" from x = 0 to x = 2.
    private static byte[] model() {
        byte[] buf = new byte[76];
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
        }
        String uri = "data:application/octet-stream;base64," + Base64.encodeNoNewline(buf);
        String json = "{\"asset\":{\"version\":\"2.0\"},"
                + "\"buffers\":[{\"byteLength\":76,\"uri\":\"" + uri + "\"}],"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36},"
                + "{\"buffer\":0,\"byteOffset\":36,\"byteLength\":6},"
                + "{\"buffer\":0,\"byteOffset\":44,\"byteLength\":8},"
                + "{\"buffer\":0,\"byteOffset\":52,\"byteLength\":24}],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"},"
                + "{\"bufferView\":2,\"componentType\":5126,\"count\":2,\"type\":\"SCALAR\",\"min\":[0],\"max\":[1]},"
                + "{\"bufferView\":3,\"componentType\":5126,\"count\":2,\"type\":\"VEC3\"}],"
                + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,0,0,1],"
                + "\"metallicFactor\":0.5,\"roughnessFactor\":0.25}}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1,\"material\":0}]}],"
                + "\"nodes\":[{\"name\":\"root\",\"children\":[1]},{\"name\":\"body\",\"mesh\":0}],"
                + "\"scenes\":[{\"nodes\":[0]}],\"scene\":0,"
                + "\"animations\":[{\"name\":\"Slide\",\"samplers\":[{\"input\":2,\"output\":3}],"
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
        assertEquals(1, r.animations.size());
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
        a.setLoop(AnimationAction.LOOP_ONCE, 0).play();
        mixer.update(5f);
        assertEquals(2f, body.position.x, 1e-4f);
    }
}
