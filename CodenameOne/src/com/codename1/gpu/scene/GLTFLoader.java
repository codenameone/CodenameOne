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

import com.codename1.gpu.GltfLoader;
import com.codename1.gpu.GltfScene;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Material;
import com.codename1.gpu.Matrix4;
import com.codename1.io.Util;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// Loads a glTF 2.0 model (`.glb`, or `.gltf` with embedded buffers) into a
/// tree of `Object3D`s, as three.js `GLTFLoader`. Parsing is
/// `com.codename1.gpu.GltfLoader.loadScene`; this builds the scene graph,
/// materials and animation clips over it.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import com.codename1.io.Util;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// GLTFLoader.Result gltf = GLTFLoader.parse(Util.readInputStream(
///         Display.getInstance().getResourceAsStream(null, "/robot.glb")));
/// scene.add(gltf.scene);
/// AnimationMixer mixer = new AnimationMixer(gltf.scene);
/// mixer.clipAction(gltf.animations.get(0)).play();
/// Clock clock = new Clock();
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// view.setAnimationLoop(t -> mixer.update(clock.getDelta()));
/// ```
///
/// Loading is synchronous; three.js's callback `load(url, onLoad)` becomes a
/// plain call, which may run on any thread before the result is added to a
/// scene. Skinned meshes become `SkinnedMesh`, deformed by their skeleton.
public final class GLTFLoader {
    private GLTFLoader() {
    }

    /// Loads a model from a stream, which is closed.
    ///
    /// #### Parameters
    ///
    /// - `in`: the `.glb` or `.gltf` bytes
    ///
    /// #### Returns
    ///
    /// the scene graph and clips
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream cannot be read
    public static Result parse(InputStream in) throws IOException {
        try {
            return parse(Util.readInputStream(in));
        } finally {
            Util.cleanup(in);
        }
    }

    /// Loads a model from bytes.
    ///
    /// #### Parameters
    ///
    /// - `data`: the `.glb` or `.gltf` bytes
    ///
    /// #### Returns
    ///
    /// the scene graph and clips
    public static Result parse(byte[] data) {
        GltfScene gs = GltfLoader.loadScene(data);
        Result r = new Result();
        r.source = gs;
        Object3D[] nodes = new Object3D[gs.getNodeCount()];
        boolean[] joint = new boolean[nodes.length];
        for (int i = 0; i < gs.getSkinCount(); i++) {
            for (int j : gs.getSkin(i).getJoints()) {
                if (j >= 0 && j < joint.length) {
                    joint[j] = true;
                }
            }
        }
        for (int i = 0; i < nodes.length; i++) {
            GltfScene.Node n = gs.getNode(i);
            Object3D g = joint[i] ? new Bone() : new Group();
            g.name = n.getName();
            float[] t = n.getTranslation();
            float[] q = n.getRotation();
            float[] s = n.getScale();
            if (t != null) {
                g.position.set(t[0], t[1], t[2]);
            }
            if (q != null) {
                g.setQuaternion(q);
            }
            if (s != null) {
                g.scale.set(s[0], s[1], s[2]);
            }
            nodes[i] = g;
        }
        for (int i = 0; i < nodes.length; i++) {
            int[] kids = gs.getNode(i).getChildren();
            if (kids != null) {
                for (int k : kids) {
                    nodes[i].add(nodes[k]);
                }
            }
        }
        SceneMaterial[] materials = new SceneMaterial[gs.getMaterialCount()];
        for (int i = 0; i < materials.length; i++) {
            materials[i] = new GltfMaterial(gs, gs.getMaterial(i));
        }
        Skeleton[] skeletons = new Skeleton[gs.getSkinCount()];
        for (int i = 0; i < skeletons.length; i++) {
            GltfScene.Skin skin = gs.getSkin(i);
            int[] js = skin.getJoints();
            float[] ibm = skin.getInverseBindMatrices();
            List<Bone> bones = new ArrayList<Bone>();
            List<float[]> inverses = new ArrayList<float[]>();
            for (int k = 0; k < js.length; k++) {
                // a joint outside the node list keeps its slot with a bone at the origin
                bones.add(js[k] >= 0 && js[k] < nodes.length ? (Bone) nodes[js[k]] : new Bone());
                float[] inv = new float[16];
                if (ibm != null && ibm.length >= (k + 1) * 16) {
                    System.arraycopy(ibm, k * 16, inv, 0, 16);
                } else {
                    Matrix4.setIdentity(inv);
                }
                inverses.add(inv);
            }
            skeletons[i] = new Skeleton(bones, inverses);
        }
        for (int i = 0; i < gs.getPrimitiveCount(); i++) {
            GltfScene.Primitive p = gs.getPrimitive(i);
            BufferGeometry geo = new BufferGeometry();
            geo.setPositions(p.getPositions());
            if (p.getNormals() != null) {
                geo.setNormals(p.getNormals());
            }
            if (p.getTexcoords() != null) {
                geo.setUvs(p.getTexcoords());
            }
            if (p.getIndices() != null) {
                geo.setIndex(p.getIndices());
            }
            int mi = p.getMaterial();
            SceneMaterial mat = mi >= 0 && mi < materials.length ? materials[mi] : new MeshStandardMaterial();
            int node = p.getNode();
            int skinIndex = node >= 0 && node < nodes.length ? gs.getNode(node).getSkin() : -1;
            MeshNode mesh;
            if (p.isSkinned() && skinIndex >= 0 && skinIndex < skeletons.length) {
                mesh = new SkinnedMesh(geo, mat).setSkinWeights(p.getJoints(), p.getWeights())
                        .bind(skeletons[skinIndex]);
            } else {
                mesh = new MeshNode(geo, mat);
            }
            if (node >= 0 && node < nodes.length) {
                nodes[node].add(mesh);
            } else {
                r.scene.add(mesh);
            }
        }
        int[] roots = gs.getRoots();
        if (roots != null) {
            for (int root : roots) {
                r.scene.add(nodes[root]);
            }
        }
        for (int i = 0; i < gs.getAnimationCount(); i++) {
            r.animations.add(new AnimationClip(gs.getAnimation(i), nodes));
        }
        return r;
    }

    /// What `parse` returns, as the three.js `gltf` object.
    public static final class Result {
        /// The model's root.
        public final Group scene = new Group();
        /// The animation clips, for an `AnimationMixer`.
        public final List<AnimationClip> animations = new ArrayList<AnimationClip>();
        GltfScene source;

        /// The parsed glTF data underneath, for skins and anything this
        /// layer does not map.
        ///
        /// #### Returns
        ///
        /// the engine scene
        public GltfScene getSource() {
            return source;
        }
    }

    /// A standard material whose textures come from the glTF file and are
    /// uploaded on first draw.
    static final class GltfMaterial extends MeshStandardMaterial {
        private final GltfScene scene;
        private final GltfScene.MaterialInfo info;
        private boolean uploaded;
        private GraphicsDevice device;

        GltfMaterial(GltfScene scene, GltfScene.MaterialInfo info) {
            this.scene = scene;
            this.info = info;
            int base = info.getBaseColor();
            color = base & 0xffffff;
            opacity = ((base >>> 24) & 0xff) / 255f;
            transparent = info.isBlend();
            if (transparent) {
                depthWrite = false;
            }
            side = info.isDoubleSided() ? DOUBLE_SIDE : FRONT_SIDE;
            metalness = info.getMetallic();
            roughness = info.getRoughness();
            emissive = info.getEmissive() & 0xffffff;
        }

        @Override
        protected void prepare(GraphicsDevice d) {
            super.prepare(d);
            if (!uploaded) {
                uploaded = true;
                device = d;
                map = scene.getTexture(d, info.getImage());
            }
        }

        @Override
        protected void configure(Material m) {
            super.configure(m);
            if (device != null) {
                info.applyMaps(scene, device, m);
            }
        }
    }
}
