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

/// A tube swept along a curve, as three.js `TubeGeometry`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
/// import java.util.Arrays;
///
/// Curve path = new CatmullRomCurve3(Arrays.asList(new Vector3(-2, 0, 0), new Vector3(0, 1, 1),
///         new Vector3(2, 0, 0)));
/// MeshNode tube = new MeshNode(new TubeGeometry(path, 64, 0.2f, 8, false), new MeshStandardMaterial(0x44aa88));
/// ```
public class TubeGeometry extends BufferGeometry {
    /// Creates a tube with 64 segments, radius 1 and 8 sides.
    ///
    /// #### Parameters
    ///
    /// - `path`: the curve
    public TubeGeometry(Curve path) {
        this(path, 64, 1f, 8, false);
    }

    /// Creates a tube.
    ///
    /// #### Parameters
    ///
    /// - `path`: the curve
    ///
    /// - `tubularSegments`: steps along the curve
    ///
    /// - `radius`: the radius
    ///
    /// - `radialSegments`: sides around
    ///
    /// - `closed`: whether the ends meet
    public TubeGeometry(Curve path, int tubularSegments, float radius, int radialSegments, boolean closed) {
        int ts = Math.max(1, tubularSegments);
        int rs = Math.max(3, radialSegments);
        Curve.FrenetFrames f = path.computeFrenetFrames(ts, closed);
        int cols = rs + 1;
        float[] pos = new float[(ts + 1) * cols * 3];
        float[] nrm = new float[pos.length];
        float[] uv = new float[(ts + 1) * cols * 2];
        Vector3 p = new Vector3();
        for (int i = 0; i <= ts; i++) {
            path.getPointAt(closed && i == ts ? 0f : (float) i / ts, p);
            Vector3 n = f.normals[closed && i == ts ? 0 : i];
            Vector3 b = f.binormals[closed && i == ts ? 0 : i];
            for (int j = 0; j <= rs; j++) {
                double v = (double) j / rs * Math.PI * 2;
                float sin = (float) Math.sin(v);
                float cos = (float) -Math.cos(v);
                float nx = cos * n.x + sin * b.x;
                float ny = cos * n.y + sin * b.y;
                float nz = cos * n.z + sin * b.z;
                int k = (i * cols + j) * 3;
                nrm[k] = nx;
                nrm[k + 1] = ny;
                nrm[k + 2] = nz;
                pos[k] = p.x + radius * nx;
                pos[k + 1] = p.y + radius * ny;
                pos[k + 2] = p.z + radius * nz;
                uv[(i * cols + j) * 2] = (float) i / ts;
                uv[(i * cols + j) * 2 + 1] = (float) j / rs;
            }
        }
        int[] idx = new int[ts * rs * 6];
        int q = 0;
        for (int i = 1; i <= ts; i++) {
            for (int j = 1; j <= rs; j++) {
                int a = cols * (i - 1) + (j - 1);
                int bb = cols * i + (j - 1);
                int c = cols * i + j;
                int d = cols * (i - 1) + j;
                idx[q++] = a;
                idx[q++] = bb;
                idx[q++] = d;
                idx[q++] = bb;
                idx[q++] = c;
                idx[q++] = d;
            }
        }
        setPositions(pos);
        setNormals(nrm);
        setUvs(uv);
        setIndex(idx);
    }
}
