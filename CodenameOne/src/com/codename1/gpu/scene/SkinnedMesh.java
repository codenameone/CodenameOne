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

/// A mesh deformed by a `Skeleton`, as three.js `SkinnedMesh`. Each vertex
/// names up to four bones with weights (`setSkinWeights`, three.js's
/// `skinIndex` and `skinWeight` attributes); every frame the vertices are
/// blended from the bones' current world matrices. `GLTFLoader` builds these
/// for skinned glTF meshes, and `AnimationMixer` moves the bones.
///
/// Skinning runs on the CPU, refilling the same GPU buffers, and is skipped
/// on frames where no bone moved. A placed bone matrix is
/// `inverse(meshWorld) * boneWorld * boneInverse`, so the mesh's own node
/// transform cancels out, as glTF requires.
public class SkinnedMesh extends MeshNode {
    // This node's posed copy of `geometry`, built when a skeleton binds.
    private BufferGeometry skinned;
    /// The skeleton, or null to draw the mesh as it was given.
    public Skeleton skeleton;
    private int[] skinIndex = new int[0];
    private float[] skinWeight = new float[0];
    private float[] bindPositions;
    private float[] bindNormals;
    private float[] posed;
    private float[] posedNormals;
    private float[] placed = new float[0];
    private float[] lastPlaced = new float[0];
    private final float[] inverseWorld = new float[16];
    private final float[] scratch = new float[16];
    private final float[] boneScratch = new float[16];

    /// Creates a skinned mesh; call `setSkinWeights` and `bind` before it
    /// deforms.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the geometry in its bind pose
    ///
    /// - `material`: the material
    public SkinnedMesh(BufferGeometry geometry, SceneMaterial material) {
        super(geometry, material);
    }

    /// Sets the bones and weights of every vertex.
    ///
    /// #### Parameters
    ///
    /// - `indices`: four bone indices per vertex, into `skeleton.bones`
    ///
    /// - `weights`: four weights per vertex, summing to 1
    ///
    /// #### Returns
    ///
    /// this mesh
    public SkinnedMesh setSkinWeights(int[] indices, float[] weights) {
        int n = geometry.getVertexCount() * 4;
        if (indices.length < n || weights.length < n) {
            throw new IllegalArgumentException("four indices and weights per vertex are required");
        }
        skinIndex = indices;
        skinWeight = weights;
        bindPositions = null;
        return this;
    }

    /// Attaches a skeleton, as three.js `bind`. The geometry as it is now is
    /// the bind pose.
    ///
    /// #### Parameters
    ///
    /// - `skeleton`: the skeleton
    ///
    /// #### Returns
    ///
    /// this mesh
    public SkinnedMesh bind(Skeleton skeleton) {
        this.skeleton = skeleton;
        bindPositions = null;
        return this;
    }

    /// Returns the geometry to the bind pose.
    public void pose() {
        if (bindPositions != null) {
            System.arraycopy(bindPositions, 0, posed, 0, posed.length);
            if (bindNormals != null) {
                System.arraycopy(bindNormals, 0, posedNormals, 0, posedNormals.length);
            }
            skinned.setNeedsUpdate();
        }
    }

    private void captureBindPose() {
        if (geometry.getNormals() == null) {
            geometry.computeVertexNormals();
        }
        bindPositions = copy(geometry.getPositions());
        bindNormals = geometry.getNormals() == null ? null : copy(geometry.getNormals());
        posed = copy(bindPositions);
        // The pose is written into a geometry of this node's own: the source
        // geometry stays in the bind pose, so two skinned nodes that share one
        // glTF mesh each draw their own pose.
        if (skinned != null) {
            // a rebind replaces the posed copy; free the old one's GPU buffers
            skinned.dispose();
        }
        skinned = new BufferGeometry();
        skinned.setPositions(posed);
        if (bindNormals != null) {
            posedNormals = copy(bindNormals);
            skinned.setNormals(posedNormals);
        }
        if (geometry.getUvs() != null) {
            skinned.setUvs(geometry.getUvs());
        }
        if (geometry.getIndex() != null) {
            skinned.setIndex(geometry.getIndex());
        }
        lastPlaced = new float[0];
    }

    @Override
    protected BufferGeometry renderGeometry() {
        return skinned != null ? skinned : geometry;
    }

    private static float[] copy(float[] a) {
        float[] c = new float[a.length];
        System.arraycopy(a, 0, c, 0, a.length);
        return c;
    }

    @Override
    void beforeRender(SceneCamera camera) {
        skin();
    }

    /// Poses the vertices from the bones' current world matrices. The
    /// renderer calls it each frame; call it yourself to read posed
    /// positions (for a raycast, say) without rendering.
    public void skin() {
        Skeleton s = skeleton;
        if (s == null || skinIndex.length == 0 || geometry == null) {
            return;
        }
        if (bindPositions == null) {
            captureBindPose();
        }
        float[] boneMatrices = s.getBoneMatrices();
        int bones = boneMatrices.length / 16;
        if (placed.length != bones * 16) {
            placed = new float[bones * 16];
        }
        if (!Matrix4.invert(getMatrixWorld(), inverseWorld)) {
            Matrix4.setIdentity(inverseWorld);
        }
        float[] one = scratch;
        float[] bone = boneScratch;
        for (int b = 0; b < bones; b++) {
            System.arraycopy(boneMatrices, b * 16, bone, 0, 16);
            Matrix4.multiply(inverseWorld, bone, one);
            System.arraycopy(one, 0, placed, b * 16, 16);
        }
        if (sameAs(placed, lastPlaced)) {
            return;
        }
        if (lastPlaced.length != placed.length) {
            lastPlaced = new float[placed.length];
        }
        System.arraycopy(placed, 0, lastPlaced, 0, placed.length);
        deform(bones);
        skinned.setNeedsUpdate();
    }

    private static boolean sameAs(float[] a, float[] b) {
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    private void deform(int bones) {
        float[] m = placed;
        float[] bp = bindPositions;
        float[] bn = bindNormals;
        int n = bp.length / 3;
        for (int v = 0; v < n; v++) {
            // blend the affine part of up to four bone matrices
            float m0 = 0;
            float m1 = 0;
            float m2 = 0;
            float m4 = 0;
            float m5 = 0;
            float m6 = 0;
            float m8 = 0;
            float m9 = 0;
            float m10 = 0;
            float m12 = 0;
            float m13 = 0;
            float m14 = 0;
            float total = 0;
            for (int k = 0; k < 4; k++) {
                float w = skinWeight[v * 4 + k];
                int b = skinIndex[v * 4 + k];
                if (w == 0f || b < 0 || b >= bones) {
                    continue;
                }
                int o = b * 16;
                total += w;
                m0 += w * m[o];
                m1 += w * m[o + 1];
                m2 += w * m[o + 2];
                m4 += w * m[o + 4];
                m5 += w * m[o + 5];
                m6 += w * m[o + 6];
                m8 += w * m[o + 8];
                m9 += w * m[o + 9];
                m10 += w * m[o + 10];
                m12 += w * m[o + 12];
                m13 += w * m[o + 13];
                m14 += w * m[o + 14];
            }
            int i = v * 3;
            float x = bp[i];
            float y = bp[i + 1];
            float z = bp[i + 2];
            if (total <= 0f) {
                posed[i] = x;
                posed[i + 1] = y;
                posed[i + 2] = z;
                if (bn != null) {
                    posedNormals[i] = bn[i];
                    posedNormals[i + 1] = bn[i + 1];
                    posedNormals[i + 2] = bn[i + 2];
                }
                continue;
            }
            float inv = 1f / total;
            posed[i] = (m0 * x + m4 * y + m8 * z + m12) * inv;
            posed[i + 1] = (m1 * x + m5 * y + m9 * z + m13) * inv;
            posed[i + 2] = (m2 * x + m6 * y + m10 * z + m14) * inv;
            if (bn != null) {
                float nx = bn[i];
                float ny = bn[i + 1];
                float nz = bn[i + 2];
                float ox = m0 * nx + m4 * ny + m8 * nz;
                float oy = m1 * nx + m5 * ny + m9 * nz;
                float oz = m2 * nx + m6 * ny + m10 * nz;
                float len = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
                if (len > 0f) {
                    ox /= len;
                    oy /= len;
                    oz /= len;
                }
                posedNormals[i] = ox;
                posedNormals[i + 1] = oy;
                posedNormals[i + 2] = oz;
            }
        }
    }
}
