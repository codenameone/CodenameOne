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

import com.codename1.gpu.PrimitiveType;

/// Every edge of a geometry's triangles, once each, as line segments: three.js
/// `WireframeGeometry`. Draw it with `LineSegments`.
public class WireframeGeometry extends BufferGeometry {
    /// Builds the edges of a geometry.
    ///
    /// #### Parameters
    ///
    /// - `source`: a triangle geometry
    public WireframeGeometry(BufferGeometry source) {
        float[] p = source.getPositions();
        int[] idx = source.getIndex();
        int tris = (idx != null ? idx.length : source.getVertexCount()) / 3;
        EdgeSet edges = new EdgeSet(tris * 3);
        for (int t = 0; t < tris; t++) {
            for (int e = 0; e < 3; e++) {
                int a = vertex(idx, t * 3 + e);
                int b = vertex(idx, t * 3 + (e + 1) % 3);
                edges.add(Math.min(a, b), Math.max(a, b));
            }
        }
        setPositions(edges.positions(p));
        setPrimitiveType(PrimitiveType.LINES);
    }

    static int vertex(int[] idx, int i) {
        return idx != null ? idx[i] : i;
    }

    /// Unique vertex index pairs, in the order first seen.
    static final class EdgeSet {
        private int[] pairs;
        private int count;
        private int[] table;

        EdgeSet(int expected) {
            pairs = new int[Math.max(2, expected * 2)];
            int size = 16;
            while (size < expected * 2) {
                size <<= 1;
            }
            table = new int[size];
            for (int i = 0; i < size; i++) {
                table[i] = -1;
            }
        }

        boolean add(int a, int b) {
            int mask = table.length - 1;
            int h = (a * 73856093 ^ b * 19349663) & mask;
            while (table[h] >= 0) {
                int e = table[h];
                if (pairs[e * 2] == a && pairs[e * 2 + 1] == b) {
                    return false;
                }
                h = (h + 1) & mask;
            }
            if (count * 2 + 2 > pairs.length) {
                int[] n = new int[pairs.length * 2];
                System.arraycopy(pairs, 0, n, 0, count * 2);
                pairs = n;
            }
            table[h] = count;
            pairs[count * 2] = a;
            pairs[count * 2 + 1] = b;
            count++;
            if (count * 2 > table.length) {
                rehash();
            }
            return true;
        }

        private void rehash() {
            int[] t = new int[table.length * 2];
            for (int i = 0; i < t.length; i++) {
                t[i] = -1;
            }
            int mask = t.length - 1;
            for (int e = 0; e < count; e++) {
                int h = (pairs[e * 2] * 73856093 ^ pairs[e * 2 + 1] * 19349663) & mask;
                while (t[h] >= 0) {
                    h = (h + 1) & mask;
                }
                t[h] = e;
            }
            table = t;
        }

        float[] positions(float[] p) {
            float[] out = new float[count * 6];
            for (int e = 0; e < count; e++) {
                System.arraycopy(p, pairs[e * 2] * 3, out, e * 6, 3);
                System.arraycopy(p, pairs[e * 2 + 1] * 3, out, e * 6 + 3, 3);
            }
            return out;
        }
    }
}
