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

import com.codename1.gpu.GltfScene;
import com.codename1.gpu.Quaternion;

import java.util.ArrayList;
import java.util.List;

/// Plays animation clips on a model, as three.js `AnimationMixer`. Call
/// `update` once per frame with the time since the last frame.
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
/// AnimationAction walk = mixer.clipAction(AnimationClip.findByName(gltf.animations, "Walk"));
/// walk.play();
/// Clock clock = new Clock();
/// SceneView view = new SceneView(scene, camera);
/// form.add(BorderLayout.CENTER, view);
/// view.setAnimationLoop(t -> mixer.update(clock.getDelta()));
/// ```
///
/// Actions playing on the same objects blend by `weight`, so `crossFadeTo`
/// eases from one clip to the next.
public class AnimationMixer {
    private final Object3D root;
    private final List<AnimationAction> actions = new ArrayList<AnimationAction>();
    private final float[] sample = new float[4];
    private final float[] q = new float[4];
    /// Overall speed of every action.
    public float timeScale = 1f;

    /// Creates a mixer for a model.
    ///
    /// #### Parameters
    ///
    /// - `root`: the model, as returned in `GLTFLoader.Result.scene`
    public AnimationMixer(Object3D root) {
        this.root = root;
    }

    /// The action for a clip, created on first request.
    ///
    /// #### Parameters
    ///
    /// - `clip`: the clip
    ///
    /// #### Returns
    ///
    /// the action, not yet playing
    public AnimationAction clipAction(AnimationClip clip) {
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            if (actions.get(i).clip == clip) { // NOPMD CompareObjectsWithEquals - identity is the intent
                return actions.get(i);
            }
        }
        AnimationAction a = new AnimationAction(clip);
        actions.add(a);
        return a;
    }

    /// Stops every action.
    public void stopAllAction() {
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            actions.get(i).stop();
        }
    }

    /// The model this mixer animates.
    ///
    /// #### Returns
    ///
    /// the root
    public Object3D getRoot() {
        return root;
    }

    /// Advances every playing action and writes the poses.
    ///
    /// #### Parameters
    ///
    /// - `deltaSeconds`: time since the previous update
    public void update(float deltaSeconds) {
        float dt = deltaSeconds * timeScale;
        // Pass 1: total weight per target per path, so poses normalize.
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            AnimationAction a = actions.get(i);
            if (!a.isRunning() && a.weight <= 0f) {
                continue;
            }
            float t = a.isRunning() ? a.advance(dt) : a.time;
            if (!a.isRunning() || a.weight <= 0f) {
                continue;
            }
            apply(a, t, normalizer(a));
        }
    }

    /// Weight of `a` relative to every running action that shares its first
    /// target, so two actions at full weight average rather than add.
    private float normalizer(AnimationAction a) {
        float total = 0f;
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            AnimationAction o = actions.get(i);
            if (o.isRunning() && o.weight > 0f && sharesTargets(o.clip, a.clip)) {
                total += o.weight;
            }
        }
        return total <= 0f ? 0f : a.weight / total;
    }

    private static boolean sharesTargets(AnimationClip x, AnimationClip y) {
        return x == y || x.targets == y.targets; // NOPMD CompareObjectsWithEquals - identity is the intent
    }

    private boolean first(AnimationAction a) {
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            AnimationAction o = actions.get(i);
            if (o.isRunning() && o.weight > 0f && sharesTargets(o.clip, a.clip)) {
                return o == a; // NOPMD CompareObjectsWithEquals - identity is the intent
            }
        }
        return true;
    }

    private void apply(AnimationAction a, float t, float w) {
        boolean overwrite = first(a);
        GltfScene.Channel[] channels = a.clip.source.getChannels();
        for (GltfScene.Channel c : channels) {
            int node = c.getNode();
            if (node < 0 || node >= a.clip.targets.length) {
                continue;
            }
            Object3D o = a.clip.targets[node];
            c.sample(t, sample);
            switch (c.getPath()) {
                case GltfScene.Channel.TRANSLATION:
                    blend(o.position, sample, w, overwrite);
                    break;
                case GltfScene.Channel.SCALE:
                    blend(o.scale, sample, w, overwrite);
                    break;
                case GltfScene.Channel.ROTATION:
                    if (overwrite) {
                        o.setQuaternion(sample);
                    } else {
                        o.getQuaternion(q);
                        float[] r = new float[4];
                        Quaternion.slerp(q, sample, w, r);
                        o.setQuaternion(r);
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private static void blend(Vector3 v, float[] s, float w, boolean overwrite) {
        if (overwrite) {
            v.set(s[0], s[1], s[2]);
        } else {
            v.lerp(new Vector3(s[0], s[1], s[2]), w);
        }
    }
}
