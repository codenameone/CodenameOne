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

import com.codename1.ui.Image;

/// Six square images facing +X, -X, +Y, -Y, +Z and -Z, as three.js
/// `CubeTexture`. The engine works with equirectangular panoramas, so
/// `getImage()` resamples the faces into one, for `Scene.backgroundImage`,
/// `Scene.environmentImage` or a material.
///
/// Each face is read by the OpenGL cube map rules (the major axis picks the
/// face, the other two its texel), which skybox packs are drawn for.
public class CubeTexture {
    private final Image[] faces;
    private final int width;
    private Image panorama;

    /// Creates a cube texture.
    ///
    /// #### Parameters
    ///
    /// - `faces`: px, nx, py, ny, pz, nz
    public CubeTexture(Image[] faces) {
        this(faces, 1024);
    }

    /// Creates a cube texture with the width of its panorama.
    ///
    /// #### Parameters
    ///
    /// - `faces`: px, nx, py, ny, pz, nz
    ///
    /// - `panoramaWidth`: width of `getImage()`; its height is half that
    public CubeTexture(Image[] faces, int panoramaWidth) {
        if (faces.length != 6) {
            throw new IllegalArgumentException("a cube texture needs six faces");
        }
        for (int f = 0; f < 6; f++) {
            // each face is sampled as an n x n grid; anything else would read
            // with the wrong row stride
            if (faces[f] == null || faces[f].getWidth() != faces[f].getHeight()) {
                throw new IllegalArgumentException("cube face " + f + " must be a square image");
            }
        }
        this.faces = new Image[6];
        System.arraycopy(faces, 0, this.faces, 0, 6);
        this.width = Math.max(4, panoramaWidth);
    }

    /// The faces, px, nx, py, ny, pz, nz.
    ///
    /// #### Parameters
    ///
    /// - `i`: the face index
    ///
    /// #### Returns
    ///
    /// the face image
    public Image getFace(int i) {
        return faces[i];
    }

    /// The faces as one equirectangular panorama, made on first call and kept:
    /// the faces are read once, so build it outside the animation loop.
    ///
    /// #### Returns
    ///
    /// the panorama, twice as wide as it is tall
    public Image getImage() {
        if (panorama == null) {
            panorama = Image.createImage(toPanorama(), width, width / 2);
        }
        return panorama;
    }

    int[] toPanorama() {
        int h = width / 2;
        int[][] px = new int[6][];
        int[] size = new int[6];
        for (int f = 0; f < 6; f++) {
            size[f] = faces[f].getWidth();
            px[f] = faces[f].getRGB();
        }
        int[] out = new int[width * h];
        float[] dir = new float[3];
        for (int y = 0; y < h; y++) {
            double theta = Math.PI * (y + 0.5) / h;
            double st = Math.sin(theta);
            for (int x = 0; x < width; x++) {
                // the direction EnvironmentMaps and the background sphere use
                double phi = 2 * Math.PI * ((x + 0.5) / width - 0.5);
                dir[0] = (float) (Math.cos(phi) * st);
                dir[1] = (float) Math.cos(theta);
                dir[2] = (float) (Math.sin(phi) * st);
                out[y * width + x] = sample(px, size, dir[0], dir[1], dir[2]);
            }
        }
        return out;
    }

    /// The colour of the cube along a direction, by the cube map rules.
    static int sample(int[][] px, int[] size, float x, float y, float z) {
        float ax = Math.abs(x);
        float ay = Math.abs(y);
        float az = Math.abs(z);
        int face;
        float sc;
        float tc;
        float ma;
        if (ax >= ay && ax >= az) {
            ma = ax;
            face = x > 0 ? 0 : 1;
            sc = x > 0 ? -z : z;
            tc = -y;
        } else if (ay >= az) {
            ma = ay;
            face = y > 0 ? 2 : 3;
            sc = x;
            tc = y > 0 ? z : -z;
        } else {
            ma = az;
            face = z > 0 ? 4 : 5;
            sc = z > 0 ? x : -x;
            tc = -y;
        }
        int n = size[face];
        float s = (sc / ma + 1f) * 0.5f;
        float t = (tc / ma + 1f) * 0.5f;
        int i = Math.min(n - 1, Math.max(0, (int) (s * n)));
        int j = Math.min(n - 1, Math.max(0, (int) (t * n)));
        int[] p = px[face];
        int k = j * n + i;
        return k < p.length ? p[k] | 0xff000000 : 0xff000000;
    }
}
