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
import com.codename1.gpu.shader.ShaderMaterial;
import com.codename1.gpu.shader.ShaderNode;

/// `MeshStandardMaterial` with three.js `MeshPhysicalMaterial`'s extra
/// layers, as far as the engine shades them:
///
/// - `clearcoat`: a second, glossy specular lobe of the main light over the
///   base, weighted by Fresnel, as on car paint or varnish.
/// - `sheen`: a soft rim of `sheenColor` toward grazing angles, as on cloth.
/// - `transmission`: see-through blending of what is behind; there is no
///   refraction.
///
/// While clearcoat or sheen is on, the material uses a node shader and point
/// and spot lights do not reach it.
public class MeshPhysicalMaterial extends MeshStandardMaterial {
    /// Strength of the clear coat, 0 to 1.
    public float clearcoat;
    /// Roughness of the clear coat, 0 to 1.
    public float clearcoatRoughness;
    /// Strength of the sheen, 0 to 1.
    public float sheen;
    /// Colour of the sheen, 0xRRGGBB.
    public int sheenColor = 0xffffff;
    /// Roughness of the sheen, 0 to 1; rougher spreads it wider.
    public float sheenRoughness = 1f;
    /// How much light passes through, 0 to 1.
    public float transmission;
    /// Index of refraction; it sets the strength of reflections at normal
    /// incidence, as in three.js.
    public float ior = 1.5f;
    private static final String EMISSIVE_MAP = "cn1EmissiveMap";
    private ShaderMaterial shader;
    private String builtKey;

    /// Creates a white physical material.
    public MeshPhysicalMaterial() {
    }

    /// Creates a physical material of a colour.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    public MeshPhysicalMaterial(int color) {
        super(color);
    }

    @Override
    public boolean isBlended() {
        return super.isBlended() || transmission > 0f;
    }

    @Override
    public Material toEngineMaterial() {
        boolean wasTransparent = transparent;
        float wasOpacity = opacity;
        if (transmission > 0f) {
            transparent = true;
            opacity = wasOpacity * (1f - Math.min(1f, transmission) * 0.9f);
        }
        try {
            return super.toEngineMaterial();
        } finally {
            transparent = wasTransparent;
            opacity = wasOpacity;
        }
    }

    @Override
    protected void configure(Material m) {
        super.configure(m);
        if (clearcoat > 0f || sheen > 0f) {
            ShaderMaterial s = shader();
            if (emissiveMap != null) {
                s.setTexture(EMISSIVE_MAP, emissiveMap);
            }
            m.setShader(s);
        } else {
            m.setShader(null);
        }
    }

    private ShaderMaterial shader() {
        String key = clearcoat + "/" + clearcoatRoughness + "/" + sheen + "/" + sheenColor + "/" + sheenRoughness
                + "/" + ior + "/" + (emissiveMap != null);
        if (shader == null || !key.equals(builtKey)) {
            builtKey = key;
            ShaderNode n = ShaderNode.worldNormal();
            ShaderNode v = ShaderNode.viewDir();
            ShaderNode l = ShaderNode.sunDir();
            ShaderNode nv = ShaderNode.saturate(ShaderNode.dot(n, v));
            ShaderNode nl = ShaderNode.saturate(ShaderNode.dot(n, l));
            float f0 = (ior - 1f) / (ior + 1f);
            f0 *= f0;
            // Schlick
            ShaderNode fresnel = ShaderNode.pow(nv.oneMinus(), 5f).mul(1f - f0).add(f0);
            ShaderNode h = ShaderNode.normalize(v.add(l));
            float gloss = 2f / Math.max(0.002f, clearcoatRoughness * clearcoatRoughness * clearcoatRoughness
                    * clearcoatRoughness) - 2f;
            ShaderNode spec = ShaderNode.pow(ShaderNode.saturate(ShaderNode.dot(n, h)), Math.max(1f, gloss))
                    .mul((gloss + 8f) / 25.13f).mul(nl);
            ShaderNode coat = ShaderNode.sunColor().mul(spec.mul(fresnel).mul(clearcoat));
            ShaderNode rim = ShaderNode.pow(nv.oneMinus(), 1f + 4f * (1f - sheenRoughness))
                    .mul(nl.mul(0.5f).add(0.5f)).mul(sheen);
            ShaderNode sheenTerm = ShaderNode.color(sheenColor).mul(ShaderNode.sunColor()).mul(rim);
            // the hook replaces the engine's emissive term, so it carries the
            // emissive colour and map itself
            ShaderNode glow = ShaderNode.color(emissive);
            shader = new ShaderMaterial();
            if (emissiveMap != null) {
                shader.declareTexture(EMISSIVE_MAP, emissiveMap);
                glow = glow.mul(ShaderNode.sample(EMISSIVE_MAP, ShaderNode.uv()).rgb());
            }
            shader.set(ShaderMaterial.Hook.EMISSIVE, coat.add(sheenTerm).add(glow));
        }
        return shader;
    }
}
