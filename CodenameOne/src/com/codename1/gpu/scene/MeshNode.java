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

import com.codename1.gpu.PrimitiveType;

/// A geometry drawn with a material: three.js `Mesh`. It is called
/// `MeshNode` because `com.codename1.gpu.Mesh` is the GPU vertex data this
/// draws, and both packages are usually imported together.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1),
///         new MeshStandardMaterial(0x44aa88));
/// scene.add(cube);
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
public class MeshNode extends Object3D {
    /// The vertex data.
    public BufferGeometry geometry;
    /// How it is shaded.
    public SceneMaterial material;

    /// Creates a mesh with an empty geometry and a white standard material.
    public MeshNode() {
        this(new BufferGeometry(), new MeshStandardMaterial());
    }

    /// Creates a mesh with a white standard material.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the vertex data
    public MeshNode(BufferGeometry geometry) {
        this(geometry, new MeshStandardMaterial());
    }

    /// Creates a mesh.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the vertex data
    ///
    /// - `material`: how it is shaded
    public MeshNode(BufferGeometry geometry, SceneMaterial material) {
        this.geometry = geometry;
        this.material = material;
    }

    /// How the geometry's vertices are assembled.
    ///
    /// #### Returns
    ///
    /// triangles for a mesh
    protected PrimitiveType primitiveType() {
        return PrimitiveType.TRIANGLES;
    }

    /// The geometry the renderer draws; `geometry` unless a subclass derives
    /// another from it, as `LineLoop` closes its line.
    ///
    /// #### Returns
    ///
    /// the geometry to draw
    protected BufferGeometry renderGeometry() {
        return geometry;
    }

    /// The model matrix the renderer draws with; the world matrix unless a
    /// subclass faces the camera, as `Sprite` does.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera of the frame
    ///
    /// #### Returns
    ///
    /// 16 floats, column major
    protected float[] renderMatrix(SceneCamera camera) {
        return getMatrixWorld();
    }
}
