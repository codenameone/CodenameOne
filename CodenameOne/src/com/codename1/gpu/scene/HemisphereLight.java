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

/// Sky color from above fading to ground color from below, as three.js
/// `HemisphereLight`. Drawn through the engine environment's hemisphere.
public class HemisphereLight extends SceneLight {
    /// The ground color, `0xRRGGBB`.
    public int groundColor;

    /// Creates a white over white hemisphere light.
    public HemisphereLight() {
        this(0xffffff, 0xffffff, 1f);
    }

    /// Creates a hemisphere light of intensity 1.
    ///
    /// #### Parameters
    ///
    /// - `skyColor`: `0xRRGGBB` from above
    ///
    /// - `groundColor`: `0xRRGGBB` from below
    public HemisphereLight(int skyColor, int groundColor) {
        this(skyColor, groundColor, 1f);
    }

    /// Creates a hemisphere light.
    ///
    /// #### Parameters
    ///
    /// - `skyColor`: `0xRRGGBB` from above
    ///
    /// - `groundColor`: `0xRRGGBB` from below
    ///
    /// - `intensity`: brightness multiplier
    public HemisphereLight(int skyColor, int groundColor, float intensity) {
        super(skyColor, intensity);
        this.groundColor = groundColor;
    }
}
