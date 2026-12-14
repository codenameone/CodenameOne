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

import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Material;
import com.codename1.gpu.Texture;
import com.codename1.gpu.shader.ShaderMaterial;
import com.codename1.gpu.shader.ShaderNode;
import com.codename1.ui.Image;

/// Takes its shading from a "material capture" image of a lit sphere, looked
/// up by the view space normal, as three.js `MeshMatcapMaterial`. No lights
/// are needed. Without a matcap it shades from grey below to light above.
public class MeshMatcapMaterial extends NodeMaterial {
    private static final String MATCAP = "cn1Matcap";
    /// The matcap texture.
    public Texture matcap;
    /// A matcap image, uploaded on first draw.
    public Image matcapImage;
    private Texture ownedMatcap;
    private Image uploaded;

    /// Creates the material.
    public MeshMatcapMaterial() {
        super(Material.Type.UNLIT);
    }

    @Override
    String graphKey() {
        return matcap == null ? "plain" : "map";
    }

    @Override
    protected void prepare(GraphicsDevice device) {
        super.prepare(device);
        if (matcapImage != null && matcapImage != uploaded) { // NOPMD CompareObjectsWithEquals - identity is the intent
            uploaded = matcapImage;
            Texture old = ownedMatcap;
            matcap = device.createTexture(matcapImage);
            ownedMatcap = matcap;
            if (old != null) {
                device.dispose(old);
            }
        }
    }

    @Override
    protected void moveTextures(GraphicsDevice oldDevice) {
        super.moveTextures(oldDevice);
        if (ownedMatcap != null) {
            BufferGeometry.retireTexture(oldDevice, ownedMatcap);
            if (matcap == ownedMatcap) { // NOPMD CompareObjectsWithEquals - identity is the intent
                matcap = null;
            }
            ownedMatcap = null;
            uploaded = null;
        }
    }

    @Override
    protected void releaseTextures(GraphicsDevice device) {
        super.releaseTextures(device);
        if (ownedMatcap != null) {
            if (matcap == ownedMatcap) { // NOPMD CompareObjectsWithEquals - identity is the intent
                matcap = null;
            }
            device.dispose(ownedMatcap);
            ownedMatcap = null;
            uploaded = null;
        }
    }

    @Override
    ShaderMaterial build() {
        ShaderMaterial s = withCameraBasis(new ShaderMaterial());
        ShaderNode uv = viewNormal().xy().mul(0.495f).add(0.5f);
        ShaderNode shade;
        if (matcap != null) {
            s.declareTexture(MATCAP, matcap);
            shade = ShaderNode.sample(MATCAP, uv).rgb();
        } else {
            ShaderNode g = uv.y().mul(0.6f).add(0.2f);
            shade = ShaderNode.vec(g, g, g);
        }
        ShaderNode base = ShaderNode.baseColor();
        return s.set(ShaderMaterial.Hook.BASE_COLOR, ShaderNode.vec(base.rgb().mul(shade), base.w()));
    }

    @Override
    protected void configure(Material m) {
        super.configure(m);
        if (matcap != null) {
            shader().setTexture(MATCAP, matcap);
        }
    }
}
