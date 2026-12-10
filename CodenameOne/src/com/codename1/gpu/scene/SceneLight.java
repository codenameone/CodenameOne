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

/// The base of the scene lights (three.js `Light`): a color and an intensity.
public abstract class SceneLight extends Object3D {
    /// The light's color, `0xRRGGBB`.
    public int color = 0xffffff;
    /// Brightness multiplier.
    public float intensity = 1f;
    // marks a light already handed to the environment during one frame
    boolean localLightAdded;

    /// Creates a light.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    ///
    /// - `intensity`: brightness multiplier
    protected SceneLight(int color, float intensity) {
        this.color = color;
        this.intensity = intensity;
    }

    @Override
    protected boolean lookAtFlipsForward() {
        return true;
    }

    /// The color scaled by the intensity, clamped, as opaque ARGB.
    ///
    /// #### Returns
    ///
    /// ARGB
    public int scaledColor() {
        return scale(color, intensity);
    }

    static int scale(int rgb, float k) {
        int r = Math.min(255, Math.round(((rgb >> 16) & 0xff) * k));
        int g = Math.min(255, Math.round(((rgb >> 8) & 0xff) * k));
        int b = Math.min(255, Math.round((rgb & 0xff) * k));
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }
}
