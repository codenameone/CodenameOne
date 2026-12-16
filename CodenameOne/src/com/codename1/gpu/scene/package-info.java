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

/// A three.js-shaped scene graph over `com.codename1.gpu`: `Scene`,
/// `Object3D`, `MeshNode` (three.js `Mesh`), geometries, materials, lights,
/// cameras, `SceneView` (renderer plus animation loop), `OrbitControls`,
/// `Raycaster` and `Clock`.
///
/// Code written for three.js ports almost line by line: the names, the
/// constructors and the public `position` / `rotation` / `scale` fields
/// match, and the engine writes every shader. The differences are that
/// numbers are `float`, `Mesh` is `MeshNode`, colors are `0xRRGGBB` ints, and
/// the animation loop runs on the GPU thread. The skill reference
/// `threejs-to-cn1.md` maps the whole API, and `three-parity.md` lists
/// what is done, partial and missing.
package com.codename1.gpu.scene;
