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

/// Extruded 3D text, as three.js `TextGeometry`: the font's outlines through
/// `ExtrudeGeometry`. The text starts at x = 0 on the baseline y = 0. A
/// geometry holds at most 65536 vertices, so keep strings short or split them
/// across meshes.
public class TextGeometry extends ExtrudeGeometry {
    /// The three.js text settings.
    public static class TextOptions extends ExtrudeGeometry.ExtrudeOptions {
        /// The font.
        public SceneFont font;
        /// The em size in world units.
        public float size = 100f;

        /// Creates settings with three.js defaults: depth 50, no bevel.
        public TextOptions() {
            depth = 50f;
            bevelEnabled = false;
            bevelThickness = 10f;
            bevelSize = 8f;
        }
    }

    /// Creates text without a bevel.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `font`: the font
    ///
    /// - `size`: the em size
    ///
    /// - `depth`: the extrusion depth
    public TextGeometry(String text, SceneFont font, float size, float depth) {
        this(text, options(font, size, depth));
    }

    /// Creates text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `options`: the settings; `font` is required
    public TextGeometry(String text, TextOptions options) {
        super(requireFont(options).generateShapes(text, options.size), options);
    }

    private static SceneFont requireFont(TextOptions options) {
        SceneFont f = options.font;
        if (f == null) {
            throw new IllegalArgumentException("TextOptions.font is required");
        }
        return f;
    }

    private static TextOptions options(SceneFont font, float size, float depth) {
        TextOptions o = new TextOptions();
        o.font = font;
        o.size = size;
        o.depth = depth;
        return o;
    }
}
