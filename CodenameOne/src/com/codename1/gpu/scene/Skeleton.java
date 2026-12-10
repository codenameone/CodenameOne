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

import com.codename1.gpu.Matrix4;

import java.util.ArrayList;
import java.util.List;

/// The bones of a skinned model and the inverse of each one's rest
/// transform, as three.js `Skeleton`. `getBoneMatrices` gives the per-bone
/// skinning matrices -- current world transform times inverse rest -- that a
/// skinned draw needs.
public class Skeleton {
    /// The bones, in joint order.
    public final List<Bone> bones = new ArrayList<Bone>();
    /// The inverse of each bone's world transform at rest, 16 floats each.
    public final List<float[]> boneInverses = new ArrayList<float[]>();
    private float[] boneMatrices = new float[0];
    private final float[] scratch = new float[16];

    /// Creates a skeleton and takes the bones' current pose as the rest pose.
    ///
    /// #### Parameters
    ///
    /// - `bones`: the bones, in joint order
    public Skeleton(List<Bone> bones) {
        this.bones.addAll(bones);
        calculateInverses();
    }

    /// Creates a skeleton with known rest transforms.
    ///
    /// #### Parameters
    ///
    /// - `bones`: the bones, in joint order
    ///
    /// - `boneInverses`: each bone's inverse rest world matrix
    public Skeleton(List<Bone> bones, List<float[]> boneInverses) {
        this.bones.addAll(bones);
        this.boneInverses.addAll(boneInverses);
    }

    /// Takes the bones' current world transforms as the rest pose.
    public void calculateInverses() {
        boneInverses.clear();
        for (int i = 0; i < bones.size(); i++) { // NOPMD ForLoopCanBeForeach - also indexes boneInverses
            Bone b = bones.get(i);
            b.updateMatrixWorld();
            float[] inv = new float[16];
            if (!Matrix4.invert(b.getMatrixWorld(), inv)) {
                Matrix4.setIdentity(inv);
            }
            boneInverses.add(inv);
        }
    }

    /// Returns the bone with a name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// the bone, or null
    public Bone getBoneByName(String name) {
        for (int i = 0; i < bones.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            if (name.equals(bones.get(i).name)) {
                return bones.get(i);
            }
        }
        return null;
    }

    /// Returns each bone's skinning matrix, current world times inverse rest,
    /// 16 floats per bone in joint order. The array is reused.
    ///
    /// #### Returns
    ///
    /// the matrices
    public float[] getBoneMatrices() {
        int n = bones.size();
        if (boneMatrices.length != n * 16) {
            boneMatrices = new float[n * 16];
        }
        float[] tmp = scratch;
        for (int i = 0; i < n; i++) {
            Matrix4.multiply(bones.get(i).getMatrixWorld(), boneInverses.get(i), tmp);
            System.arraycopy(tmp, 0, boneMatrices, i * 16, 16);
        }
        return boneMatrices;
    }
}
