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

import com.codename1.gpu.Material;

/// The material of a `Points` cloud, as three.js `PointsMaterial`. Points are
/// drawn unlit.
public class PointsMaterial extends SceneMaterial {
    /// The point size in pixels. Honored where the backend supports sized
    /// points; see the parity table.
    public float size = 1f;

    /// Creates a white material.
    public PointsMaterial() {
        super(Material.Type.UNLIT);
    }

    /// Creates a material of one color.
    ///
    /// #### Parameters
    ///
    /// - `color`: `0xRRGGBB`
    public PointsMaterial(int color) {
        this();
        this.color = color;
    }

    @Override
    protected void configure(Material m) {
    }
}
