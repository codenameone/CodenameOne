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

import com.codename1.gpu.Quaternion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// view.setAnimationLoop(t -> mixer.update(clock.getDelta()));
/// ```
///
/// Actions playing on the same objects blend by their effective weight, as
/// three.js does: a weighted average of the clips, with whatever weight is
/// missing below 1 taken from the pose the model had before it was animated.
/// So `crossFadeTo` eases from one clip to the next, and `fadeIn` on a lone
/// action eases in from the rest pose.
public class AnimationMixer {
    private final Object3D root;
    private final List<AnimationAction> actions = new ArrayList<AnimationAction>();
    private final float[] sample = new float[4];
    private final float[] tmp = new float[4];
    private final Map<Object3D, Pose> poses = new HashMap<Object3D, Pose>();
    // The values of `poses`, walked every frame without an iterator.
    private final List<Pose> poseList = new ArrayList<Pose>();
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
        a.poses = bind(clip);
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
        // Advance everything first, so every blend this frame sees this
        // frame's weights.
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            actions.get(i).advance(dt);
        }
        for (int i = 0; i < poseList.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            poseList.get(i).clear();
        }
        for (int i = 0; i < actions.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            AnimationAction a = actions.get(i);
            float w = a.getEffectiveWeight();
            if (w > 0f) {
                accumulate(a, w);
            }
        }
        for (int i = 0; i < poseList.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            poseList.get(i).write();
        }
    }

    // one pose per track; null where the track's object is not under the root
    private Pose[] bind(AnimationClip clip) {
        Pose[] out = new Pose[clip.tracks.length];
        for (int i = 0; i < out.length; i++) {
            KeyframeTrack t = clip.tracks[i];
            Object3D o = t.target;
            if (o == null) {
                o = t.objectName.length() == 0 || t.objectName.equals(root.name) ? root
                        : root.getObjectByName(t.objectName);
            }
            if (o != null) {
                Pose p = poses.get(o);
                if (p == null) {
                    p = new Pose(o);
                    poses.put(o, p);
                    poseList.add(p);
                }
                out[i] = p;
            }
        }
        return out;
    }

    private void accumulate(AnimationAction a, float w) {
        KeyframeTrack[] tracks = a.clip.tracks;
        for (int i = 0; i < tracks.length; i++) {
            Pose p = a.poses[i];
            if (p == null) {
                continue;
            }
            KeyframeTrack c = tracks[i];
            int path = c.path;
            c.sample(a.sampleTime, sample);
            float total = p.weight[path];
            float[] acc = p.value[path];
            if (total == 0f) {
                System.arraycopy(sample, 0, acc, 0, 4);
            } else if (path == KeyframeTrack.ROTATION) {
                Quaternion.slerp(acc, sample, w / (total + w), tmp);
                System.arraycopy(tmp, 0, acc, 0, 4);
            } else {
                float f = w / (total + w);
                for (int j = 0; j < 3; j++) {
                    acc[j] += (sample[j] - acc[j]) * f;
                }
            }
            p.weight[path] = total + w;
        }
    }

    /// Per animated object: the rest pose captured before the first write,
    /// and this frame's accumulated value and weight per path.
    static final class Pose {
        final Object3D target;
        final float[] weight = new float[3];
        final float[][] value = new float[3][4];
        final float[][] rest = new float[3][];
        private final float[] out = new float[4];

        Pose(Object3D target) {
            this.target = target;
        }

        void clear() {
            for (int i = 0; i < weight.length; i++) {
                weight[i] = 0f;
            }
        }

        void write() {
            for (int k = 0; k < weight.length; k++) {
                float w = weight[k];
                Object3D o = target;
                if (w <= 0f) {
                    continue;
                }
                int path = k;
                if (rest[k] == null) {
                    rest[k] = read(o, path);
                }
                float[] v = value[k];
                if (w < 1f) {
                    if (path == 1) {
                        Quaternion.slerp(rest[k], v, w, out);
                    } else {
                        for (int j = 0; j < 3; j++) {
                            out[j] = rest[k][j] + (v[j] - rest[k][j]) * w;
                        }
                    }
                    v = out;
                }
                if (path == 0) {
                    o.position.set(v[0], v[1], v[2]);
                } else if (path == 2) {
                    o.scale.set(v[0], v[1], v[2]);
                } else {
                    o.setQuaternion(v);
                }
            }
        }

        private static float[] read(Object3D o, int path) {
            float[] r = new float[4];
            if (path == 0) {
                r[0] = o.position.x;
                r[1] = o.position.y;
                r[2] = o.position.z;
            } else if (path == 2) {
                r[0] = o.scale.x;
                r[1] = o.scale.y;
                r[2] = o.scale.z;
            } else {
                o.getQuaternion(r);
            }
            return r;
        }
    }
}
