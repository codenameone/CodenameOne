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
import com.codename1.util.MathUtil;

/// The table as real geometry: a racetrack of felt, a padded rail swept
/// round its edge, and the wooden apron below. Lit by the scene's light,
/// so the rail catches a highlight and throws a shadow on the felt, which
/// a painted oval never could.
///
/// The outline is a superellipse, `|x/a|^n + |z/b|^n = 1`: with `n`
/// near 2.6 it is the rounded-off rectangle of a real card table rather
/// than an ellipse. `a` is the half width across the screen, `b` the half
/// depth away from the camera.
final class TableMesh {
    static final float EXPONENT = 2.6f;
    static final int SEGMENTS = 96;

    private TableMesh() {
    }

    /// The point of the outline at angle `t`, pushed out by `grow`.
    static float[] outline(float a, float b, double t, float grow) {
        double c = Math.cos(t);
        double s = Math.sin(t);
        double e = 2.0 / EXPONENT;
        float x = (float) ((c < 0 ? -1 : 1) * MathUtil.pow(Math.abs(c), e) * a);
        float z = (float) ((s < 0 ? -1 : 1) * MathUtil.pow(Math.abs(s), e) * b);
        if (grow == 0) {
            return new float[] {x, z, 0, 0};
        }
        // The outward normal, from the tangent of neighbouring points.
        float[] p = outline(a, b, t - 0.002, 0);
        float[] q = outline(a, b, t + 0.002, 0);
        float tx = q[0] - p[0];
        float tz = q[1] - p[1];
        float len = (float) Math.sqrt(tx * tx + tz * tz);
        float nx = tz / len;
        float nz = -tx / len;
        return new float[] {x + nx * grow, z + nz * grow, nx, nz};
    }

    /// The playing surface: a fan from the centre, its texture spread over
    /// the outline's bounds.
    static Mesh felt(float a, float b) {
        int ring = SEGMENTS + 1;
        float[] v = new float[(1 + ring) * 8];
        int o = put(v, 0, 0, 0, 0, 0, 1, 0, 0.5f, 0.5f);
        for (int i = 0; i <= SEGMENTS; i++) {
            float[] p = outline(a, b, 2 * Math.PI * i / SEGMENTS, 0);
            o = put(v, o, p[0], 0, p[1], 0, 1, 0, 0.5f + p[0] / (2 * a), 0.5f + p[1] / (2 * b));
        }
        int[] idx = new int[SEGMENTS * 3];
        int k = 0;
        for (int i = 0; i < SEGMENTS; i++) {
            idx[k++] = 0;
            idx[k++] = 2 + i;
            idx[k++] = 1 + i;
        }
        return mesh(v, idx);
    }

    /// The rail: a round cushion of radius `r` swept along the outline,
    /// sitting just outside the felt and rising a little above it.
    static Mesh rail(float a, float b, float r) {
        int around = 18;
        int ring = SEGMENTS + 1;
        float[] v = new float[ring * (around + 1) * 8];
        int o = 0;
        for (int i = 0; i <= SEGMENTS; i++) {
            float[] p = outline(a, b, 2 * Math.PI * i / SEGMENTS, r * 0.85f);
            for (int j = 0; j <= around; j++) {
                // From under the inside edge, over the top, to the outside.
                double th = Math.PI * (1.15 - 1.3 * j / (double) around);
                float cx = (float) Math.cos(th);
                float cy = (float) Math.sin(th);
                float nx = p[2] * -cx;
                float nz = p[3] * -cx;
                o = put(v, o, p[0] + nx * r, r * 0.55f + cy * r * 0.8f, p[1] + nz * r,
                        nx, cy, nz, i / (float) SEGMENTS * 12, j / (float) around);
            }
        }
        int[] idx = new int[SEGMENTS * around * 6];
        int k = 0;
        int row = around + 1;
        for (int i = 0; i < SEGMENTS; i++) {
            for (int j = 0; j < around; j++) {
                int p0 = i * row + j;
                int p1 = (i + 1) * row + j;
                idx[k++] = p0;
                idx[k++] = p1;
                idx[k++] = p0 + 1;
                idx[k++] = p0 + 1;
                idx[k++] = p1;
                idx[k++] = p1 + 1;
            }
        }
        return mesh(v, idx);
    }

    /// The apron: a band of wood from under the rail down toward the floor.
    static Mesh apron(float a, float b, float grow, float top, float bottom) {
        int ring = SEGMENTS + 1;
        float[] v = new float[ring * 2 * 8];
        int o = 0;
        for (int i = 0; i <= SEGMENTS; i++) {
            float[] p = outline(a, b, 2 * Math.PI * i / SEGMENTS, grow);
            float u = i / (float) SEGMENTS * 8;
            o = put(v, o, p[0], top, p[1], p[2], 0, p[3], u, 0);
            o = put(v, o, p[0] * 0.94f, bottom, p[1] * 0.94f, p[2], -0.3f, p[3], u, 1);
        }
        int[] idx = new int[SEGMENTS * 6];
        int k = 0;
        for (int i = 0; i < SEGMENTS; i++) {
            int t0 = i * 2;
            int t1 = (i + 1) * 2;
            idx[k++] = t0;
            idx[k++] = t1;
            idx[k++] = t0 + 1;
            idx[k++] = t0 + 1;
            idx[k++] = t1;
            idx[k++] = t1 + 1;
        }
        return mesh(v, idx);
    }

    private static Mesh mesh(float[] v, int[] idx) {
        VertexBuffer vb = new VertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, v.length / 8);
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
