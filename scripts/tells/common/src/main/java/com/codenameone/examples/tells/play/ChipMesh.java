/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.play;

import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PrimitiveType;
import com.codename1.gpu.VertexBuffer;
import com.codename1.gpu.VertexFormat;

/// A poker chip: a short cylinder of radius 1 and height 1, centred on the
/// origin. The caps map the chip face texture ([Paint#chip]) as a disc; the
/// edge samples the same texture just inside its rim, so the edge inserts
/// painted there run around the side of the chip as stripes.
final class ChipMesh {
    private ChipMesh() {
    }

    static Mesh create(int segments) {
        int ring = segments + 1;
        // Top cap: centre + ring. Bottom cap: centre + ring. Side: two rings.
        int count = (1 + ring) * 2 + ring * 2;
        float[] v = new float[count * 8];
        int o = 0;
        for (int cap = 0; cap < 2; cap++) {
            float y = cap == 0 ? 0.5f : -0.5f;
            float ny = cap == 0 ? 1 : -1;
            o = put(v, o, 0, y, 0, 0, ny, 0, 0.5f, 0.5f);
            for (int i = 0; i <= segments; i++) {
                double a = 2 * Math.PI * i / segments;
                float c = (float) Math.cos(a);
                float s = (float) Math.sin(a);
                o = put(v, o, c, y, s, 0, ny, 0, 0.5f + 0.5f * c, 0.5f + 0.5f * s);
            }
        }
        for (int side = 0; side < 2; side++) {
            float y = side == 0 ? 0.5f : -0.5f;
            for (int i = 0; i <= segments; i++) {
                double a = 2 * Math.PI * i / segments;
                float c = (float) Math.cos(a);
                float s = (float) Math.sin(a);
                o = put(v, o, c, y, s, c, 0, s, 0.5f + 0.47f * c, 0.5f + 0.47f * s);
            }
        }
        int[] idx = new int[segments * 3 * 2 + segments * 6];
        int k = 0;
        int top = 0;
        int bottom = 1 + ring;
        int sideTop = (1 + ring) * 2;
        int sideBottom = sideTop + ring;
        for (int i = 0; i < segments; i++) {
            idx[k++] = top;
            idx[k++] = top + 2 + i;
            idx[k++] = top + 1 + i;
            idx[k++] = bottom;
            idx[k++] = bottom + 1 + i;
            idx[k++] = bottom + 2 + i;
            idx[k++] = sideTop + i;
            idx[k++] = sideTop + i + 1;
            idx[k++] = sideBottom + i;
            idx[k++] = sideBottom + i;
            idx[k++] = sideTop + i + 1;
            idx[k++] = sideBottom + i + 1;
        }
        VertexBuffer vb = new VertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, count);
        vb.setData(v);
        IndexBuffer ib = new IndexBuffer(idx.length);
        ib.setData(idx);
        return new Mesh(vb, ib, PrimitiveType.TRIANGLES);
    }

    private static int put(float[] v, int o, float x, float y, float z, float nx, float ny, float nz,
            float u, float t) {
        v[o] = x;
        v[o + 1] = y;
        v[o + 2] = z;
        v[o + 3] = nx;
        v[o + 4] = ny;
        v[o + 5] = nz;
        v[o + 6] = u;
        v[o + 7] = t;
        return o + 8;
    }
}
