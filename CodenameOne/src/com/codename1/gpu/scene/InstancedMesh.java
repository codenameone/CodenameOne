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

/// Many copies of one geometry and material, each with its own transform and
/// color, drawn as one object: forests, crowds, particle meshes. As three.js
/// `InstancedMesh`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import com.codename1.gpu.Matrix4;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// InstancedMesh trees = new InstancedMesh(new ConeGeometry(0.2f, 0.6f),
///         new MeshStandardMaterial(0x2e8b57), 500);
/// for (int i = 0; i < 500; i++) {
///     float a = i * 2.4f;
///     float r = 0.3f * (float) Math.sqrt(i);
///     trees.setMatrixAt(i, Matrix4.translation(r * (float) Math.cos(a), 0, r * (float) Math.sin(a)));
/// }
/// scene.add(trees);
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
public class InstancedMesh extends MeshNode {
    private final float[] matrices;
    private final float[] world;
    private int[] colors;
    private final float[] a = new float[16];
    private final float[] r = new float[16];
    /// How many copies are drawn, up to the capacity.
    public int count;

    /// Creates the copies, each at the identity transform.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the shared geometry
    ///
    /// - `material`: the shared material
    ///
    /// - `count`: the capacity, and the initial number drawn
    public InstancedMesh(BufferGeometry geometry, SceneMaterial material, int count) {
        super(geometry, material);
        this.count = count;
        matrices = new float[count * 16];
        world = new float[count * 16];
        float[] id = Matrix4.identity();
        for (int i = 0; i < count; i++) {
            System.arraycopy(id, 0, matrices, i * 16, 16);
        }
    }

    /// Sets one copy's transform, relative to this object.
    ///
    /// #### Parameters
    ///
    /// - `index`: the copy
    ///
    /// - `matrix`: 16 column-major floats; copied
    public void setMatrixAt(int index, float[] matrix) {
        System.arraycopy(matrix, 0, matrices, index * 16, 16);
    }

    /// Reads one copy's transform.
    ///
    /// #### Parameters
    ///
    /// - `index`: the copy
    ///
    /// - `out`: 16 floats to fill
    public void getMatrixAt(int index, float[] out) {
        System.arraycopy(matrices, index * 16, out, 0, 16);
    }

    /// Sets one copy's color, which tints the material's.
    ///
    /// #### Parameters
    ///
    /// - `index`: the copy
    ///
    /// - `rgb`: `0xRRGGBB`
    public void setColorAt(int index, int rgb) {
        if (colors == null) {
            colors = new int[matrices.length / 16];
            for (int i = 0; i < colors.length; i++) {
                colors[i] = 0xffffffff;
            }
        }
        colors[index] = 0xff000000 | (rgb & 0xffffff);
    }

    /// Kept so ported code that sets three.js
    /// `instanceMatrix.needsUpdate = true` has a place to call; the copies
    /// are read every frame anyway.
    public void setNeedsUpdate() {
    }

    /// The per copy colors, or null.
    ///
    /// #### Returns
    ///
    /// ARGB per copy
    int[] getColors() {
        return colors;
    }

    /// Every copy's world transform, for this frame.
    float[] worldMatrices() {
        float[] w = getMatrixWorld();
        int n = Math.min(count, matrices.length / 16);
        for (int i = 0; i < n; i++) {
            System.arraycopy(matrices, i * 16, a, 0, 16);
            Matrix4.multiply(w, a, r);
            System.arraycopy(r, 0, world, i * 16, 16);
        }
        return world;
    }

    // How many instances are really drawn: `count` clamped to the capacity.
    int drawCount() {
        return Math.max(0, Math.min(count, matrices.length / 16));
    }
}
