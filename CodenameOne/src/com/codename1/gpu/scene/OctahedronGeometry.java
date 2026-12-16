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

/// An eight sided solid, as three.js `OctahedronGeometry`.
public class OctahedronGeometry extends PolyhedronGeometry {
    /// Creates a unit octahedron.
    public OctahedronGeometry() {
        this(1f, 0);
    }

    /// Creates a octahedron with no subdivision.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public OctahedronGeometry(float radius) {
        this(radius, 0);
    }

    /// Creates an octahedron.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `detail`: subdivision level
    public OctahedronGeometry(float radius, int detail) {
        super(new float[]{1, 0, 0, -1, 0, 0, 0, 1, 0, 0, -1, 0, 0, 0, 1, 0, 0, -1},
                new int[]{0, 2, 4, 0, 4, 3, 0, 3, 5, 0, 5, 2, 1, 2, 5, 1, 5, 3, 1, 3, 4, 1, 4, 2},
                radius, detail);
    }
}
