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

import com.codename1.gpu.Environment;
import com.codename1.gpu.PostProcess;
import com.codename1.ui.Image;

/// The root of what is drawn, as three.js `Scene`: add meshes, lights and
/// groups to it and hand it to a `SceneView`.
///
/// It is `com.codename1.gpu.scene.Scene`; `com.codename1.ui.scene.Scene` is
/// an unrelated 2D scene graph, so do not import both by wildcard.
public class Scene extends Object3D {
    /// The clear color, `0xRRGGBB` (three.js `scene.background = new
    /// Color(...)`).
    public int background = 0x000000;
    /// Exponential fog, or null (three.js `scene.fog = new FogExp2(...)`).
    public FogExp2 fog;
    /// Engine atmosphere: sky, tone mapping, exposure. Null uses the engine
    /// defaults; fog and hemisphere lights are written into it.
    public Environment environment;
    /// Post-processing (three.js `EffectComposer` with its passes), or null.
    public PostProcess postProcessing;
    /// An equirectangular panorama drawn behind everything, or null for the
    /// `background` color (three.js `scene.background = texture` with
    /// equirectangular mapping). A `CubeTexture` gives one with `getImage()`.
    public Image backgroundImage;
    /// Brightness of `backgroundImage`, as three.js `backgroundIntensity`.
    public float backgroundIntensity = 1f;
    /// An equirectangular panorama every PBR material reflects and is lit
    /// by, baked once into the environment map (three.js `scene.environment
    /// = texture`). Null leaves the environment map alone.
    public Image environmentImage;
    /// Brightness of `environmentImage`'s light.
    public float environmentIntensity = 1f;
}
