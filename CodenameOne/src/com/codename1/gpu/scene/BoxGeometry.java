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

/// An axis aligned box centred on the origin, as three.js `BoxGeometry`.
/// Each face has its own vertices, so the edges stay sharp.
public class BoxGeometry extends BufferGeometry {
    /// Creates a unit cube.
    public BoxGeometry() {
        this(1f, 1f, 1f);
    }

    /// Creates a box `size` wide and 1 high and deep, as three.js does.
    ///
    /// #### Parameters
    ///
    /// - `size`: the edge length; three.js takes width alone and defaults the rest to 1, use three arguments for that
    public BoxGeometry(float size) {
        this(size, 1f, 1f);
    }

    /// Creates a box of one cell per face.
    ///
    /// #### Parameters
    ///
    /// - `width`: size along x
    ///
    /// - `height`: size along y
    ///
    /// - `depth`: size along z
    public BoxGeometry(float width, float height, float depth) {
        this(width, height, depth, 1, 1, 1);
    }

    /// Creates a subdivided box.
    ///
    /// #### Parameters
    ///
    /// - `width`: size along x
    ///
    /// - `height`: size along y
    ///
    /// - `depth`: size along z
    ///
    /// - `widthSegments`: cells along x
    ///
    /// - `heightSegments`: cells along y
    ///
    /// - `depthSegments`: cells along z
    public BoxGeometry(float width, float height, float depth,
                       int widthSegments, int heightSegments, int depthSegments) {
        float w = width / 2f;
        float h = height / 2f;
        float d = depth / 2f;
        int ws = Math.max(1, widthSegments);
        int hs = Math.max(1, heightSegments);
        int ds = Math.max(1, depthSegments);
        // origin corner, u axis, v axis (down the face), normal
        face(-w, h, d, width, 0, 0, 0, -height, 0, 0, 0, 1, ws, hs);      // +z
        face(w, h, -d, -width, 0, 0, 0, -height, 0, 0, 0, -1, ws, hs);    // -z
        face(w, h, d, 0, 0, -depth, 0, -height, 0, 1, 0, 0, ds, hs);      // +x
        face(-w, h, -d, 0, 0, depth, 0, -height, 0, -1, 0, 0, ds, hs);    // -x
        face(-w, h, -d, width, 0, 0, 0, 0, depth, 0, 1, 0, ws, ds);       // +y
        face(-w, -h, d, width, 0, 0, 0, 0, -depth, 0, -1, 0, ws, ds);     // -y
        PlaneGeometry.flipV(this);
    }

    private void face(final float ox, final float oy, final float oz,
                      final float ux, final float uy, final float uz,
                      final float vx, final float vy, final float vz,
                      final float nx, final float ny, final float nz, int us, int vs) {
        BufferGeometry f = new BufferGeometry().fromSurface(us, vs, new Surface() {
            @Override
            public void point(float u, float v, float[] out) {
                out[0] = ox + ux * u + vx * v;
                out[1] = oy + uy * u + vy * v;
                out[2] = oz + uz * u + vz * v;
                out[3] = nx;
                out[4] = ny;
                out[5] = nz;
            }
        });
        merge(f);
    }
}
