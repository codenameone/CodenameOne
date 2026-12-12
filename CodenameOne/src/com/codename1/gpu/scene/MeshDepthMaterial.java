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

/// Shades by distance from the camera, white at the near plane fading to
/// black at the far plane, as three.js `MeshDepthMaterial`.
public class MeshDepthMaterial extends NodeMaterial {
    private static final String RANGE = "cn1DepthRange";

    /// Creates the material.
    public MeshDepthMaterial() {
        super(Material.Type.UNLIT);
        fog = false;
    }

    @Override
    ShaderMaterial build() {
        ShaderMaterial s = withCameraBasis(new ShaderMaterial()).declareUniform(RANGE, ShaderType.VEC2);
        ShaderNode back = ShaderNode.uniform(BACK, ShaderType.VEC3);
        ShaderNode range = ShaderNode.uniform(RANGE, ShaderType.VEC2);
        ShaderNode depth = ShaderNode.dot(ShaderNode.cameraPos().sub(ShaderNode.worldPos()), back);
        ShaderNode v = ShaderNode.saturate(depth.sub(range.x()).div(range.y().sub(range.x()))).oneMinus();
        return s.set(ShaderMaterial.Hook.BASE_COLOR, ShaderNode.vec(v, v, v, ShaderNode.baseColor().w()));
    }

    @Override
    void update(ShaderMaterial s, SceneCamera camera, Camera engineCamera, Light light) {
        if (engineCamera != null) {
            s.setUniform(RANGE, engineCamera.getNear(), Math.max(engineCamera.getNear() + 1e-4f,
                    engineCamera.getFar()));
        }
    }
}
