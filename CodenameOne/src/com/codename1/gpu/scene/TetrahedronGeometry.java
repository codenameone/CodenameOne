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

/// A four sided solid, as three.js `TetrahedronGeometry`.
public class TetrahedronGeometry extends PolyhedronGeometry {
    /// Creates a unit tetrahedron.
    public TetrahedronGeometry() {
        this(1f, 0);
    }

    /// Creates a tetrahedron with no subdivision.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public TetrahedronGeometry(float radius) {
        this(radius, 0);
    }

    /// Creates a tetrahedron.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `detail`: subdivision level
    public TetrahedronGeometry(float radius, int detail) {
        super(new float[]{1, 1, 1, -1, -1, 1, -1, 1, -1, 1, -1, -1},
                new int[]{2, 1, 0, 0, 3, 2, 1, 3, 0, 2, 3, 1},
                radius, detail);
    }
}
