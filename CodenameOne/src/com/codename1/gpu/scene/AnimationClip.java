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

/// A keyframed animation of a set of objects, as three.js `AnimationClip`.
/// Clips come from `GLTFLoader`; play them with an `AnimationMixer`.
public final class AnimationClip {
    final GltfScene.Animation source;
    final Object3D[] targets;

    AnimationClip(GltfScene.Animation source, Object3D[] targets) {
        this.source = source;
        this.targets = targets;
    }

    /// The clip's name.
    ///
    /// #### Returns
    ///
    /// the name, or an empty string
    public String getName() {
        return source.getName();
    }

    /// The clip's length in seconds (three.js `duration`).
    ///
    /// #### Returns
    ///
    /// the duration
    public float getDuration() {
        return source.getDuration();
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
