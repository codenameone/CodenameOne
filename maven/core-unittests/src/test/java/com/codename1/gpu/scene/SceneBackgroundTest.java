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

import com.codename1.gpu.GpuCapabilities;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Material;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.Texture;
import com.codename1.gpu.VertexBuffer;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneBackgroundTest extends UITestBase {
    private static final int[] FACE_COLORS = {0xff0000, 0x00ff00, 0x0000ff, 0xffff00, 0xff00ff, 0x00ffff};

    private static final class Recorder extends GraphicsDevice {
        final List<Material> materials = new ArrayList<Material>();
        int textures;
        int imageTextures;
        int disposedTextures;

        public GpuCapabilities getCapabilities() { // NOPMD MissingOverride
            return null;
        }

        public Texture createTexture(Image image) { // NOPMD MissingOverride
            imageTextures++;
            return new Texture(image.getWidth(), image.getHeight());
        }

        public Texture createTexture(int width, int height, int[] argb) { // NOPMD MissingOverride
            textures++;
            return new Texture(width, height);
        }

        public void clear(int argbColor, boolean color, boolean depth) { // NOPMD MissingOverride
        }

        public void setViewport(int x, int y, int width, int height) { // NOPMD MissingOverride
        }

        public void draw(Mesh mesh, Material material, float[] modelMatrix) { // NOPMD MissingOverride
            materials.add(material);
        }

        public void dispose(VertexBuffer buffer) { // NOPMD MissingOverride
        }

        public void dispose(IndexBuffer buffer) { // NOPMD MissingOverride
        }

        public void dispose(Texture texture) { // NOPMD MissingOverride
            disposedTextures++;
        }
    }

    private static CubeTexture cube() {
        Image[] faces = new Image[6];
        for (int f = 0; f < 6; f++) {
            int[] px = new int[16];
            java.util.Arrays.fill(px, 0xff000000 | FACE_COLORS[f]);
            faces[f] = Image.createImage(px, 4, 4);
        }
        return new CubeTexture(faces, 64);
    }

    @FormTest
    void cubeFacesLandWhereTheirDirectionPoints() {
        int[] pano = cube().toPanorama();
        // row 0 looks straight up, the middle row along the horizon from +x
        // (half way across) toward +z (three quarters across)
        assertEquals(0x0000ff, pano[5] & 0xffffff, "up is +Y");
        assertEquals(0xffff00, pano[31 * 64 + 5] & 0xffffff, "down is -Y");
        assertEquals(0xff0000, pano[16 * 64 + 32] & 0xffffff, "+X");
        assertEquals(0xff00ff, pano[16 * 64 + 48] & 0xffffff, "+Z");
        assertEquals(0x00ff00, pano[16 * 64 + 1] & 0xffffff, "-X");
        assertEquals(0x00ffff, pano[16 * 64 + 16] & 0xffffff, "-Z");
    }

    @FormTest
    void backgroundImageDrawsFirstAndEnvironmentImageBakesOnce() {
        Scene scene = new Scene();
        scene.add(new MeshNode(new BoxGeometry(), new MeshStandardMaterial(0xff0000)));
        Image pano = cube().getImage();
        scene.backgroundImage = pano;
        scene.backgroundIntensity = 0.5f;
        scene.environmentImage = pano;
        PerspectiveCamera cam = new PerspectiveCamera(60, 1, 0.1f, 100);
        cam.position.z = 5;
        Recorder d = new Recorder();
        SceneRenderer r = new SceneRenderer();
        r.setSize(d, 100, 100);
        r.render(d, scene, cam, 0f);
        assertEquals(2, d.materials.size());
        Material sky = d.materials.get(0);
        assertEquals(Material.Type.UNLIT, sky.getType());
        assertEquals(0x808080, sky.getColor() & 0xffffff);
        assertFalse(sky.getRenderState().isDepthTest());
        assertEquals(1, d.textures, "environment baked");
        r.render(d, scene, cam, 0f);
        assertEquals(1, d.textures, "and not again");
        scene.backgroundImage = null;
        d.materials.clear();
        r.render(d, scene, cam, 0f);
        assertEquals(1, d.materials.size());
    }

    @FormTest
    void materialFreesTheTexturesItUploaded() {
        Recorder d = new Recorder();
        MeshStandardMaterial m = new MeshStandardMaterial(0xffffff);
        m.mapImage = Image.createImage(4, 4, 0xffff0000);
        m.prepare(d);
        com.codename1.gpu.Texture first = m.map;
        assertNotNull(first);
        m.prepare(d);
        assertEquals(1, d.imageTextures, "an unchanged image is uploaded once");
        m.mapImage = Image.createImage(4, 4, 0xff00ff00);
        m.prepare(d);
        assertEquals(1, d.disposedTextures, "the replaced texture is freed");
        assertNotSame(first, m.map);
        m.dispose();
        assertEquals(1, d.disposedTextures, "dispose only queues; the GPU thread frees");
        BufferGeometry.releaseRetired(d);
        assertEquals(2, d.disposedTextures, "freed at the next frame though never drawn again");
        m.prepare(d);
        assertEquals(3, d.imageTextures, "drawn again after dispose, it uploads again");

        com.codename1.gpu.Texture mine = new com.codename1.gpu.Texture(2, 2);
        MeshBasicMaterial b = new MeshBasicMaterial(0xffffff);
        b.map = mine;
        b.prepare(d);
        b.dispose();
        BufferGeometry.releaseRetired(d);
        assertSame(mine, b.map, "a texture the caller assigned is the caller's");
        assertEquals(2, d.disposedTextures);
    }
}
