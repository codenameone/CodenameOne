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

/// Dashed lines, as three.js `LineDashedMaterial`. As in three.js the line
/// needs `computeLineDistances()` first; the distances ride in the
/// geometry's UVs.
public class LineDashedMaterial extends NodeMaterial {
    private static final String DASH = "cn1Dash";
    /// Length of each dash.
    public float dashSize = 3f;
    /// Length of each gap.
    public float gapSize = 1f;
    /// Multiplier of the line distances.
    public float scale = 1f;

    /// Creates a white dashed material.
    public LineDashedMaterial() {
        super(Material.Type.UNLIT);
    }

    /// Creates a dashed material.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    ///
    /// - `dashSize`: dash length
    ///
    /// - `gapSize`: gap length
    public LineDashedMaterial(int color, float dashSize, float gapSize) {
        this();
        this.color = color;
        this.dashSize = dashSize;
        this.gapSize = gapSize;
    }

    @Override
    ShaderMaterial build() {
        ShaderMaterial s = new ShaderMaterial().declareUniform(DASH, ShaderType.VEC3);
        ShaderNode d = ShaderNode.uniform(DASH, ShaderType.VEC3);
        ShaderNode along = ShaderNode.mod(ShaderNode.uv().x().mul(d.z()), d.x().add(d.y()));
        return s.set(ShaderMaterial.Hook.DISCARD, ShaderNode.smoothstep(0f, 1e-4f, along.sub(d.x())));
    }

    @Override
    void update(ShaderMaterial s, SceneCamera camera, Camera engineCamera, Light light) {
        s.setUniform(DASH, dashSize, gapSize, scale);
    }
}
