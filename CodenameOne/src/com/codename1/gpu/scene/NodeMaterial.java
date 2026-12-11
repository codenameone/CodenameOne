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

/// Base of the materials built from a node shader. It keeps the camera basis
/// in uniforms, since three.js shades these in view space.
abstract class NodeMaterial extends SceneMaterial {
    static final String RIGHT = "cn1CamRight";
    static final String UP = "cn1CamUp";
    static final String BACK = "cn1CamBack";
    private ShaderMaterial shader;
    private String builtKey;

    NodeMaterial(Material.Type type) {
        super(type);
    }

    /// A key of what the graph depends on; the shader is rebuilt when it
    /// changes.
    String graphKey() {
        return "";
    }

    abstract ShaderMaterial build();

    ShaderMaterial shader() {
        String k = graphKey();
        if (shader == null || !k.equals(builtKey)) {
            shader = build();
            builtKey = k;
        }
        return shader;
    }

    @Override
    protected void configure(Material m) {
        m.setShader(shader());
    }

    static ShaderMaterial withCameraBasis(ShaderMaterial s) {
        return s.declareUniform(RIGHT, ShaderType.VEC3).declareUniform(UP, ShaderType.VEC3)
                .declareUniform(BACK, ShaderType.VEC3);
    }

    /// The world normal turned into view space.
    static ShaderNode viewNormal() {
        ShaderNode n = ShaderNode.worldNormal();
        return ShaderNode.vec(ShaderNode.dot(n, ShaderNode.uniform(RIGHT, ShaderType.VEC3)),
                ShaderNode.dot(n, ShaderNode.uniform(UP, ShaderType.VEC3)),
                ShaderNode.dot(n, ShaderNode.uniform(BACK, ShaderType.VEC3)));
    }

    @Override
    void beforeDraw(SceneCamera camera, Camera engineCamera, Light light) {
        ShaderMaterial s = shader();
        if (s.getUniformSlot(RIGHT) >= 0 && camera != null) {
            // the camera's world axes; a mirrored (negatively scaled) camera
            // is not supported, as the engine view ignores that scale too
            float[] m = camera.getMatrixWorld();
            s.setUniform(RIGHT, unit(m, 0));
            s.setUniform(UP, unit(m, 4));
            s.setUniform(BACK, unit(m, 8));
        }
        update(s, camera, engineCamera, light);
    }

    void update(ShaderMaterial s, SceneCamera camera, Camera engineCamera, Light light) {
    }

    private static float[] unit(float[] m, int c) {
        float x = m[c];
        float y = m[c + 1];
        float z = m[c + 2];
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        return l == 0f ? new float[] {0f, 0f, 0f} : new float[] {x / l, y / l, z / l};
    }
}
