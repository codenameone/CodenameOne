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

import java.io.IOException;
import java.io.InputStream;

/// Builds a `CubeTexture` from six images, as three.js `CubeTextureLoader`.
/// Codename One reads the files itself (resources, `Storage`,
/// `ConnectionRequest`), so this takes images or streams rather than URLs.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import com.codename1.ui.Image;
///
/// void sky(Scene scene, Image[] faces) {
///     CubeTexture cube = CubeTextureLoader.load(faces);
///     scene.backgroundImage = cube.getImage();
///     scene.environmentImage = cube.getImage();
/// }
/// ```
public final class CubeTextureLoader {
    private CubeTextureLoader() {
    }

    /// Makes a cube texture from six images.
    ///
    /// #### Parameters
    ///
    /// - `faces`: px, nx, py, ny, pz, nz, in three.js order
    ///
    /// #### Returns
    ///
    /// the cube texture
    public static CubeTexture load(Image... faces) {
        return new CubeTexture(faces);
    }

    /// Makes a cube texture from six image streams, which are closed.
    ///
    /// #### Parameters
    ///
    /// - `faces`: px, nx, py, ny, pz, nz, in three.js order
    ///
    /// #### Returns
    ///
    /// the cube texture
    ///
    /// #### Throws
    ///
    /// - `IOException`: if an image cannot be read
    public static CubeTexture load(InputStream... faces) throws IOException {
        if (faces.length != 6) {
            throw new IllegalArgumentException("a cube texture needs six faces");
        }
        Image[] images = new Image[6];
        for (int i = 0; i < 6; i++) {
            try {
                images[i] = Image.createImage(faces[i]);
            } finally {
                faces[i].close();
            }
        }
        return new CubeTexture(images);
    }
}
