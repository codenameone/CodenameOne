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

import java.util.List;

/// A keyframed animation of a set of objects, as three.js `AnimationClip`.
/// Clips come from `GLTFLoader`, or are built from `KeyframeTrack`s; play
/// them with an `AnimationMixer`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import java.util.Arrays;
///
/// MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1));
/// cube.name = "cube";
/// AnimationClip bob = new AnimationClip("bob", -1, Arrays.<KeyframeTrack>asList(
///         new VectorKeyframeTrack("cube.position", new float[] {0, 1, 2},
///                 new float[] {0, 0, 0, 0, 1, 0, 0, 0, 0})));
/// AnimationMixer mixer = new AnimationMixer(cube);
/// mixer.clipAction(bob).play();
/// mixer.update(0.5f);
/// ```
public final class AnimationClip {
    final String name;
    final KeyframeTrack[] tracks;
    final float duration;

    /// Creates a clip from tracks.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// - `duration`: seconds, or a negative value for the end of the longest track
    ///
    /// - `tracks`: the tracks
    public AnimationClip(String name, float duration, List<KeyframeTrack> tracks) {
        this.name = name == null ? "" : name;
        this.tracks = tracks.toArray(new KeyframeTrack[tracks.size()]);
        float d = duration;
        if (d < 0f) {
            d = 0f;
            for (KeyframeTrack t : this.tracks) {
                d = Math.max(d, t.getDuration());
            }
        }
        this.duration = d;
    }

    AnimationClip(GltfScene.Animation source, Object3D[] nodes) {
        GltfScene.Channel[] channels = source.getChannels();
        KeyframeTrack[] t = new KeyframeTrack[channels.length];
        int n = 0;
        for (GltfScene.Channel c : channels) {
            int node = c.getNode();
            int path = c.getPath() == GltfScene.Channel.TRANSLATION ? KeyframeTrack.POSITION
                    : c.getPath() == GltfScene.Channel.ROTATION ? KeyframeTrack.ROTATION
                    : c.getPath() == GltfScene.Channel.SCALE ? KeyframeTrack.SCALE : -1;
            if (node < 0 || node >= nodes.length || nodes[node] == null || path < 0) {
                continue;
            }
            t[n++] = new KeyframeTrack(nodes[node], path, c.getTimes(), c.getValues(), c.isStep());
        }
        tracks = new KeyframeTrack[n];
        System.arraycopy(t, 0, tracks, 0, n);
        name = source.getName() == null ? "" : source.getName();
        duration = source.getDuration();
    }

    /// The clip's tracks.
    ///
    /// #### Returns
    ///
    /// a copy of the track list
    public KeyframeTrack[] getTracks() {
        KeyframeTrack[] out = new KeyframeTrack[tracks.length];
        System.arraycopy(tracks, 0, out, 0, tracks.length);
        return out;
    }

    /// The clip's name.
    ///
    /// #### Returns
    ///
    /// the name, or an empty string
    public String getName() {
        return name;
    }

    /// The clip's length in seconds (three.js `duration`).
    ///
    /// #### Returns
    ///
    /// the duration
    public float getDuration() {
        return duration;
    }

    /// Finds a clip by name, as three.js `AnimationClip.findByName`.
    ///
    /// #### Parameters
    ///
    /// - `clips`: the clips
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// the clip, or null
    public static AnimationClip findByName(java.util.List<AnimationClip> clips, String name) {
        for (AnimationClip c : clips) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }
}
