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

/// Light from a point in every direction, as three.js `PointLight`.
///
/// Brightness falls off as `1 / distance^decay`, and smoothly to nothing at
/// `distance` when that is above 0, as in three.js. Up to four point, spot and
/// extra directional lights shade each frame, brightest first; they cast no
/// shadows, and custom `ShaderMaterial`s ignore them.
public class PointLight extends SceneLight {
    /// Range of the light; 0 is unlimited.
    public float distance;
    /// Falloff exponent; 2 is physical, 0 is none.
    public float decay = 2f;

    /// Creates a white point light.
    public PointLight() {
        this(0xffffff, 1f);
    }

    /// Creates a point light of intensity 1.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    public PointLight(int color) {
        this(color, 1f);
    }

    /// Creates a point light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    ///
    /// - `distance`: range; 0 is unlimited
    public PointLight(int color, float intensity, float distance) {
        this(color, intensity, distance, 2f);
    }

    /// Creates a point light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    public PointLight(int color, float intensity) {
        super(color, intensity);
    }

    /// Creates a point light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    ///
    /// - `distance`: range; 0 is unlimited
    ///
    /// - `decay`: falloff exponent
    public PointLight(int color, float intensity, float distance, float decay) {
        super(color, intensity);
        this.distance = distance;
        this.decay = decay;
    }
}
