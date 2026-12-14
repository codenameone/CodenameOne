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

import java.io.IOException;

/// Reads a font for `TextGeometry`, as three.js `FontLoader`. three.js loads
/// a converted typeface JSON; this reads the TrueType (`.ttf`) file itself,
/// so ship the font as a resource and pass its bytes.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import com.codename1.io.Util;
/// import com.codename1.ui.Display;
///
/// byte[] ttf = Util.readInputStream(Display.getInstance().getResourceAsStream(null, "/Roboto.ttf"));
/// SceneFont font = FontLoader.parse(ttf);
/// MeshNode title = new MeshNode(new TextGeometry("Hello", font, 1f, 0.2f), new MeshStandardMaterial(0xffaa00));
/// ```
public final class FontLoader {
    private FontLoader() {
    }

    /// Parses a TrueType font.
    ///
    /// #### Parameters
    ///
    /// - `ttf`: the font file
    ///
    /// #### Returns
    ///
    /// the font
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the data has no TrueType outlines (an OpenType
    ///   font with CFF outlines is not read)
    public static SceneFont parse(byte[] ttf) throws IOException {
        return new SceneFont(new com.codename1.impl.pdf.TrueTypeOutlines(ttf));
    }
}
