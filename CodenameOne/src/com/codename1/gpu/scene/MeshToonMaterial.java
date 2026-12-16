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

import com.codename1.gpu.Camera;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.shader.ShaderMaterial;
import com.codename1.gpu.shader.ShaderNode;
import com.codename1.gpu.shader.ShaderType;

/// Cel shading in two tones, as three.js `MeshToonMaterial` without a
/// gradient map: the lit side at full colour, the rest at 70%, plus ambient
/// light. It is lit by the main directional light; point and spot lights do
/// not reach it.
public class MeshToonMaterial extends NodeMaterial {
    private static final String AMBIENT = "cn1ToonAmbient";
    /// Colour added regardless of light.
    public int emissive;

    /// Creates a white toon material.
    public MeshToonMaterial() {
        super(Material.Type.UNLIT);
    }

    /// Creates a toon material of a colour.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    public MeshToonMaterial(int color) {
        this();
        this.color = color;
    }

    @Override
    ShaderMaterial build() {
        ShaderMaterial s = new ShaderMaterial().declareUniform(AMBIENT, ShaderType.VEC3);
        ShaderNode ndl = ShaderNode.dot(ShaderNode.worldNormal(), ShaderNode.sunDir());
        ShaderNode band = ShaderNode.smoothstep(0.69f, 0.71f, ndl.mul(0.5f).add(0.5f)).mul(0.3f).add(0.7f);
        ShaderNode light = ShaderNode.sunColor().mul(band).add(ShaderNode.uniform(AMBIENT, ShaderType.VEC3));
        ShaderNode base = ShaderNode.baseColor();
        return s.set(ShaderMaterial.Hook.BASE_COLOR, ShaderNode.vec(base.rgb().mul(light), base.w()))
                .set(ShaderMaterial.Hook.EMISSIVE, ShaderNode.color(emissive));
    }

    @Override
    String graphKey() {
        return Integer.toHexString(emissive);
    }

    @Override
    void update(ShaderMaterial s, SceneCamera camera, Camera engineCamera, Light light) {
        int a = light.getAmbientColor();
        s.setUniform(AMBIENT, ((a >> 16) & 0xff) / 255f, ((a >> 8) & 0xff) / 255f, (a & 0xff) / 255f);
    }
}
