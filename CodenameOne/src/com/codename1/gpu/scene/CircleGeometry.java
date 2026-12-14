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

/// A flat disc in the XY plane facing +Z, as three.js `CircleGeometry`.
public class CircleGeometry extends BufferGeometry {
    /// Creates a disc of radius 1.
    public CircleGeometry() {
        this(1f, 32);
    }

    /// Creates a disc with 32 segments.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    public CircleGeometry(float radius) {
        this(radius, 32);
    }

    /// Creates a disc.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `segments`: segments around, at least 3
    public CircleGeometry(float radius, int segments) {
        this(radius, segments, 0f, (float) (Math.PI * 2));
    }

    /// Creates a disc, or a sector of one, as three.js
    /// `CircleGeometry(radius, segments, thetaStart, thetaLength)`.
    ///
    /// #### Parameters
    ///
    /// - `radius`: the radius
    ///
    /// - `segments`: segments around, at least 3
    ///
    /// - `thetaStart`: the start angle in radians, counter-clockwise from +X
    ///
    /// - `thetaLength`: the angle the sector spans
    public CircleGeometry(float radius, int segments, float thetaStart, float thetaLength) {
        int s = Math.max(3, segments);
        float[] p = new float[(s + 2) * 3];
        float[] n = new float[(s + 2) * 3];
        float[] t = new float[(s + 2) * 2];
        t[0] = 0.5f;
        t[1] = 0.5f;
        n[2] = 1f;
        for (int i = 0; i <= s; i++) {
            double a = thetaStart + (double) thetaLength * i / s;
            int k = i + 1;
            float c = (float) Math.cos(a);
            float sn = (float) Math.sin(a);
            p[k * 3] = c * radius;
            p[k * 3 + 1] = sn * radius;
            n[k * 3 + 2] = 1f;
            t[k * 2] = (c + 1f) / 2f;
            t[k * 2 + 1] = (sn + 1f) / 2f;
        }
        int[] idx = new int[s * 3];
        for (int i = 0; i < s; i++) {
            idx[i * 3] = 0;
            idx[i * 3 + 1] = i + 1;
            idx[i * 3 + 2] = i + 2;
        }
        setPositions(p);
        setNormals(n);
        setUvs(t);
        setIndex(idx);
    }

    /// Turns this disc into a horizontal cap at height `y`, facing up or down.
    BufferGeometry cap(float y, boolean up) {
        float[] p = getPositions();
        float[] n = getNormals();
        for (int i = 0; i < p.length; i += 3) {
            float px = p[i];
            float py = p[i + 1];
            p[i] = px;
            p[i + 1] = y;
            p[i + 2] = up ? -py : py;
            n[i] = 0f;
            n[i + 1] = up ? 1f : -1f;
            n[i + 2] = 0f;
        }
        orientOutward(p, n, getIndex());
        return setNeedsUpdate();
    }
}
