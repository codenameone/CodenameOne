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

/// Parallel rays like sunlight, as three.js `DirectionalLight`: it shines
/// from its `position` toward `target` (the origin by default). Set
/// `castShadow` for shadows; meshes opt in with `castShadow` and
/// `receiveShadow`. The brightest directional light is the main light and the
/// only one that casts shadows; others shade like distant point lights.
public class DirectionalLight extends SceneLight {
    /// Where the light points.
    public final Vector3 target = new Vector3();
    /// The width of the area shadows cover, in world units, centred on
    /// `target` (three.js sets this through `shadow.camera`).
    public float shadowExtent = 20f;
    /// Shadow map resolution (three.js `shadow.mapSize`).
    public int shadowMapSize = 2048;

    /// Creates a white light shining straight down.
    public DirectionalLight() {
        this(0xffffff, 1f);
    }

    /// Creates a light of intensity 1.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    public DirectionalLight(int color) {
        this(color, 1f);
    }

    /// Creates a light shining from (0, 1, 0) to the origin, as in three.js.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    public DirectionalLight(int color, float intensity) {
        super(color, intensity);
        position.set(0f, 1f, 0f);
    }
}
