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

import com.codename1.gpu.Material;
import com.codename1.gpu.Texture;

/// Physically based metal/roughness shading, as three.js
/// `MeshStandardMaterial`; the material most three.js scenes use.
public class MeshStandardMaterial extends SceneMaterial {
    /// 0 for dielectrics, 1 for metals.
    public float metalness;
    /// 0 mirror smooth to 1 fully rough; three.js defaults to 1.
    public float roughness = 1f;
    /// Light the surface gives off by itself, `0xRRGGBB`.
    public int emissive;
    /// Tangent space normal map, or null.
    public Texture normalMap;
    /// Strength of `normalMap` (three.js `normalScale`).
    public float normalScale = 1f;
    /// glTF packed metal (blue) and roughness (green) texture, or null. In
    /// three.js this is `metalnessMap` and `roughnessMap` set to one texture.
    public Texture metalnessRoughnessMap;
    /// Ambient occlusion texture, or null.
    public Texture aoMap;
    /// Strength of `aoMap`.
    public float aoMapIntensity = 1f;
    /// Emissive texture, or null.
    public Texture emissiveMap;

    /// Creates a white material.
    public MeshStandardMaterial() {
        super(Material.Type.PBR);
    }

    /// Creates a material of one color.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    public MeshStandardMaterial(int color) {
        this();
        this.color = color;
    }

    /// Creates a material.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `metalness`: 0 to 1
    ///
    /// - `roughness`: 0 to 1
    public MeshStandardMaterial(int color, float metalness, float roughness) {
        this(color);
        this.metalness = metalness;
        this.roughness = roughness;
    }

    @Override
    protected void configure(Material m) {
        m.setMetallic(metalness);
        m.setRoughness(roughness);
        m.setEmissive(argb(emissive));
        m.setNormalMap(normalMap, normalScale);
        m.setMetallicRoughnessMap(metalnessRoughnessMap);
        m.setOcclusionMap(aoMap, aoMapIntensity);
        m.setEmissiveMap(emissiveMap);
    }
}
