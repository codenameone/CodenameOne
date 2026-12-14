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

/// A cone along Y with its tip up, as three.js `ConeGeometry`.
public class ConeGeometry extends CylinderGeometry {
    /// Creates a cone of radius 1 and height 1.
    public ConeGeometry() {
        this(1f, 1f, 32);
    }

    /// Creates a cone with 32 radial segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the base radius
    ///
    /// - `height`: the height
    public ConeGeometry(float radius, float height) {
        this(radius, height, 32);
    }

    /// Creates a cone.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the base radius
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around, at least 3
    public ConeGeometry(float radius, float height, int radialSegments) {
        super(0f, radius, height, radialSegments, 1, false);
    }

    /// Creates a cone.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the base radius
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around
    ///
    /// - `heightSegments`: segments along Y
    public ConeGeometry(float radius, float height, int radialSegments, int heightSegments) {
        this(radius, height, radialSegments, heightSegments, false);
    }

    /// Creates a cone.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the base radius
    ///
    /// - `height`: the height
    ///
    /// - `radialSegments`: segments around
    ///
    /// - `heightSegments`: segments along Y
    ///
    /// - `openEnded`: true to leave out the base
    public ConeGeometry(float radius, float height, int radialSegments, int heightSegments, boolean openEnded) {
        super(0f, radius, height, radialSegments, heightSegments, openEnded);
    }
}
