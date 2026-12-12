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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A flat, filled `Shape` on the XY plane facing +Z, as three.js
/// `ShapeGeometry`. UVs are the shape's own x and y.
public class ShapeGeometry extends BufferGeometry {
    /// Creates the geometry of one shape, 12 steps per curve.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape
    public ShapeGeometry(Shape shape) {
        this(Collections.singletonList(shape), 12);
    }

    /// Creates the geometry of shapes.
    ///
    /// #### Parameters
    ///
    /// - `shapes`: the shapes
    ///
    /// - `curveSegments`: steps per curve
    public ShapeGeometry(List<Shape> shapes, int curveSegments) {
        List<Float> pos = new ArrayList<Float>();
        List<Integer> idx = new ArrayList<Integer>();
        for (Shape s : shapes) {
            List<Vector2> contour = s.getPoints(curveSegments);
            List<List<Vector2>> holes = s.getPointsHoles(curveSegments);
            int base = pos.size() / 3;
            appendPoints(pos, contour);
            for (List<Vector2> h : holes) {
                appendPoints(pos, h);
            }
            for (int[] f : ShapeUtils.triangulateShape(contour, holes)) {
                idx.add(base + f[0]);
                idx.add(base + f[1]);
                idx.add(base + f[2]);
            }
        }
        float[] p = new float[pos.size()];
        float[] n = new float[pos.size()];
        float[] uv = new float[pos.size() / 3 * 2];
        for (int i = 0; i < p.length; i++) {
            p[i] = pos.get(i);
        }
        for (int v = 0; v < p.length / 3; v++) {
            n[v * 3 + 2] = 1f;
            uv[v * 2] = p[v * 3];
            uv[v * 2 + 1] = p[v * 3 + 1];
        }
        int[] index = new int[idx.size()];
        for (int i = 0; i < index.length; i++) {
            index[i] = idx.get(i);
        }
        setPositions(p);
        setNormals(n);
        setUvs(uv);
        setIndex(index);
    }

    private static void appendPoints(List<Float> pos, List<Vector2> pts) {
        for (Vector2 v : pts) {
            pos.add(v.x);
            pos.add(v.y);
            pos.add(0f);
        }
    }
}
