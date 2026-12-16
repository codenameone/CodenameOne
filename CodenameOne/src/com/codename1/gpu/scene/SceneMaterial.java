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
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.RenderState;
import com.codename1.gpu.Texture;
import com.codename1.ui.Image;

/// The base of the three.js-shaped materials (three.js `Material`). Each one
/// configures an engine `com.codename1.gpu.Material`; the engine writes the
/// shader, so there is no GLSL here. Properties are public fields, read
/// when the object is drawn, as in three.js.
///
/// Colors are `0xRRGGBB` like three.js; `opacity` supplies the alpha.
public abstract class SceneMaterial {
    /// Front faces are drawn (three.js `FrontSide`).
    public static final int FRONT_SIDE = 0;
    /// Back faces are drawn (three.js `BackSide`).
    public static final int BACK_SIDE = 1;
    /// Both faces are drawn (three.js `DoubleSide`).
    public static final int DOUBLE_SIDE = 2;

    /// The base color, `0xRRGGBB`.
    public int color = 0xffffff;
    /// 0 transparent to 1 opaque; has effect when `transparent` is true.
    public float opacity = 1f;
    /// Whether the material blends with what is behind it.
    public boolean transparent;
    /// Whether colors add to what is behind (three.js `AdditiveBlending`).
    public boolean additive;
    /// Which faces are drawn: `FRONT_SIDE`, `BACK_SIDE` or `DOUBLE_SIDE`.
    public int side = FRONT_SIDE;
    /// The color texture, or null.
    public Texture map;
    /// An image to use as `map`, uploaded on first draw. This is what three.js
    /// `new TextureLoader().load(url)` ports to: load the `Image` with
    /// Codename One (resources, storage, network) and assign it here.
    public Image mapImage;
    /// Whether depth is tested.
    public boolean depthTest = true;
    /// Whether depth is written; transparent materials usually turn it off.
    public boolean depthWrite = true;
    /// Whether fog applies.
    public boolean fog = true;
    /// Whether objects using this material are drawn.
    public boolean visible = true;
    /// A name to find the material by, as three.js `name`.
    public String name = "";
    /// Draws triangle meshes as their edges, as three.js `wireframe`.
    public boolean wireframe;

    private final Material engine;
    private Image uploadedImage;
    // The texture this material uploaded from `mapImage`; it is the
    // material's to free, unlike a `map` the caller assigned.
    private Texture ownedMap;
    // The device that uploaded the owned textures; GPU thread only.
    private GraphicsDevice textureDevice;
    private final RenderState state = RenderState.opaque();

    /// Creates a material over an engine material type.
    ///
    /// #### Parameters
    ///
    /// - `type`: the engine shading model
    protected SceneMaterial(Material.Type type) {
        engine = new Material(type);
        engine.setRenderState(state);
    }

    /// The engine material, configured from the fields. Called by the
    /// renderer before each draw.
    ///
    /// #### Returns
    ///
    /// the engine material
    public Material toEngineMaterial() {
        int a = transparent ? Math.max(0, Math.min(255, Math.round(opacity * 255f))) : 255;
        engine.setColor((a << 24) | (color & 0xffffff));
        engine.setTexture(map);
        engine.setFogged(fog);
        state.setBlendMode(additive ? RenderState.BlendMode.ADDITIVE
                : transparent ? RenderState.BlendMode.ALPHA : RenderState.BlendMode.NONE);
        state.setDepthTest(depthTest);
        state.setDepthWrite(depthWrite);
        state.setCullMode(side == DOUBLE_SIDE ? RenderState.CullMode.NONE
                : side == BACK_SIDE ? RenderState.CullMode.FRONT : RenderState.CullMode.BACK);
        configure(engine);
        return engine;
    }

    /// Called on the GPU thread before each draw, so a material can upload
    /// textures it was given as images. Subclasses call `super.prepare`.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device about to draw
    protected void prepare(GraphicsDevice device) {
        if (textureDevice != null && textureDevice != device) { // NOPMD CompareObjectsWithEquals - identity is the intent
            // Moved to another view: its textures belong to the old device.
            // That device's next frame frees them; they upload again here.
            moveTextures(textureDevice);
        }
        textureDevice = device;
        if (mapImage != null && mapImage != uploadedImage) { // NOPMD CompareObjectsWithEquals
            uploadedImage = mapImage;
            Texture old = ownedMap;
            map = device.createTexture(mapImage);
            ownedMap = map;
            if (old != null) {
                device.dispose(old);
            }
        }
    }

    /// Hands the textures this material uploaded on `oldDevice` back to that
    /// device to free, and forgets them so they upload again on the device
    /// now drawing. Subclasses that upload their own call
    /// `super.moveTextures`.
    ///
    /// #### Parameters
    ///
    /// - `oldDevice`: the device that uploaded them
    protected void moveTextures(GraphicsDevice oldDevice) {
        if (ownedMap != null) {
            BufferGeometry.retireTexture(oldDevice, ownedMap);
            if (map == ownedMap) { // NOPMD CompareObjectsWithEquals - identity is the intent
                map = null;
            }
            ownedMap = null;
            uploadedImage = null;
        }
    }

    /// Frees, on the GPU thread, the textures this material uploaded from
    /// images; they are uploaded again if it is drawn after `dispose()`.
    /// Subclasses that upload their own call `super.releaseTextures`.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device that owns them
    protected void releaseTextures(GraphicsDevice device) {
        if (ownedMap != null) {
            if (map == ownedMap) { // NOPMD CompareObjectsWithEquals - identity is the intent
                map = null;
            }
            device.dispose(ownedMap);
            ownedMap = null;
            uploadedImage = null;
        }
    }

    /// Copies the subclass's own fields into the engine material.
    ///
    /// #### Parameters
    ///
    /// - `m`: the engine material
    protected abstract void configure(Material m);

    /// Called by the renderer before each draw with the frame's camera and
    /// main light, so a material can feed them to its shader.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the scene camera
    ///
    /// - `engineCamera`: its engine camera for this frame
    ///
    /// - `light`: the engine's main light
    void beforeDraw(SceneCamera camera, Camera engineCamera, Light light) {
    }

    /// Whether objects using this material must be drawn after the opaque
    /// ones, sorted back to front.
    ///
    /// #### Returns
    ///
    /// true when transparent or additive
    public boolean isBlended() {
        return transparent || additive;
    }

    /// Frees the textures this material uploaded from `mapImage` (and its
    /// subclasses' images), as three.js `dispose()` does. Safe from any thread:
    /// the next frame frees them on the GPU thread, and a
    /// material drawn again uploads them again. A `Texture` assigned directly
    /// is the caller's and is left alone.
    public void dispose() {
        // dispose() is called from anywhere (the EDT, after scene.remove);
        // the next frame frees the textures on the GPU thread, drawn or not.
        BufferGeometry.requestRelease(this);
    }

    GraphicsDevice textureDevice() {
        return textureDevice;
    }

    static int argb(int rgb) {
        return 0xff000000 | (rgb & 0xffffff);
    }
}
