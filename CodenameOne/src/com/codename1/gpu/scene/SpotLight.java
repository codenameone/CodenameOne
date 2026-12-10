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

/// A cone of light from a point toward a target, as three.js `SpotLight`.
/// Rendered like a `PointLight` aimed at `target` for now; the cone is
/// recorded, not yet applied. See `three-parity.md`.
public class SpotLight extends PointLight {
    /// Where the light points.
    public final Vector3 target = new Vector3();
    /// Half angle of the cone, in radians.
    public float angle = (float) (Math.PI / 3);
    /// Softness of the cone's edge, 0 to 1.
    public float penumbra;

    /// Creates a white spot light.
    public SpotLight() {
        super(0xffffff, 1f);
    }

    /// Creates a spot light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    public SpotLight(int color, float intensity) {
        super(color, intensity);
    }

    /// Creates a spot light of intensity 1.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    public SpotLight(int color) {
        this(color, 1f);
    }

    /// Creates a spot light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    ///
    /// - `distance`: range; 0 is unlimited
    ///
    /// - `angle`: half angle of the cone in radians
    public SpotLight(int color, float intensity, float distance, float angle) {
        this(color, intensity, distance, angle, 0f, 2f);
    }

    /// Creates a spot light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    ///
    /// - `distance`: range; 0 is unlimited
    ///
    /// - `angle`: half angle of the cone in radians
    ///
    /// - `penumbra`: softness of the edge, 0 to 1
    public SpotLight(int color, float intensity, float distance, float angle, float penumbra) {
        this(color, intensity, distance, angle, penumbra, 2f);
    }

    /// Creates a spot light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    ///
    /// - `distance`: range; 0 is unlimited
    ///
    /// - `angle`: half angle of the cone in radians
    ///
    /// - `penumbra`: softness of the edge, 0 to 1
    ///
    /// - `decay`: falloff exponent
    public SpotLight(int color, float intensity, float distance, float angle, float penumbra, float decay) {
        super(color, intensity, distance, decay);
        this.angle = angle;
        this.penumbra = penumbra;
    }
}
