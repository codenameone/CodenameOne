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

/// A cylinder with hemispherical ends along Y, as three.js `CapsuleGeometry`.
public class CapsuleGeometry extends LatheGeometry {
    /// Creates a capsule of radius 1 and length 1.
    public CapsuleGeometry() {
        this(1f, 1f, 8, 16);
    }

    /// Creates a capsule with 16 radial segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `length`: the length of the middle
    ///
    /// - `capSegments`: segments in each cap profile
    public CapsuleGeometry(float radius, float length, int capSegments) {
        this(radius, length, capSegments, 16);
    }

    /// Creates a capsule with 8 cap segments and 16 radial segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `length`: the length of the straight middle
    public CapsuleGeometry(float radius, float length) {
        this(radius, length, 8, 16);
    }

    /// Creates a capsule.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `length`: the length of the straight middle
    ///
    /// - `capSegments`: segments in each hemisphere's profile
    ///
    /// - `radialSegments`: segments around
    public CapsuleGeometry(float radius, float length, int capSegments, int radialSegments) {
        super(profile(radius, length, Math.max(1, capSegments)), radialSegments);
    }

    private static float[] profile(float r, float length, int caps) {
        float[] p = new float[(caps * 2 + 2) * 2];
        int k = 0;
        float h = length / 2f;
        for (int i = 0; i <= caps; i++) {
            double a = -Math.PI / 2 + Math.PI / 2 * i / caps;
            p[k++] = (float) Math.cos(a) * r;
            p[k++] = -h + (float) Math.sin(a) * r;
        }
        for (int i = 0; i <= caps; i++) {
            double a = Math.PI / 2 * i / caps;
            p[k++] = (float) Math.cos(a) * r;
            p[k++] = h + (float) Math.sin(a) * r;
        }
        return p;
    }
}
