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

/// A twenty sided solid, as three.js `IcosahedronGeometry`. With a detail of
/// 2 or more it is a smooth looking geodesic sphere.
public class IcosahedronGeometry extends PolyhedronGeometry {
    static final float T = (float) ((1 + Math.sqrt(5)) / 2);
    static final float[] VERTICES = {
        -1, T, 0, 1, T, 0, -1, -T, 0, 1, -T, 0,
        0, -1, T, 0, 1, T, 0, -1, -T, 0, 1, -T,
        T, 0, -1, T, 0, 1, -T, 0, -1, -T, 0, 1
    };
    static final int[] INDICES = {
        0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11,
        1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6, 7, 1, 8,
        3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9,
        4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1
    };

    /// Creates a unit icosahedron.
    public IcosahedronGeometry() {
        this(1f, 0);
    }

    /// Creates a icosahedron with no subdivision.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public IcosahedronGeometry(float radius) {
        this(radius, 0);
    }

    /// Creates an icosahedron.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `detail`: subdivision level
    public IcosahedronGeometry(float radius, int detail) {
        super(VERTICES, INDICES, radius, detail);
    }
}
