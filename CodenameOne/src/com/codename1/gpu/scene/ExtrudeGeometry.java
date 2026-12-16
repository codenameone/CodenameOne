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

/// A `Shape` pushed into a solid along +Z, with rounded bevels, as three.js
/// `ExtrudeGeometry`. The front cap sits at z = 0 (minus the bevel) and the
/// back at `depth`; with `extrudePath` the shape is swept along a curve
/// instead, without bevels. Faces are flat shaded, as in three.js.
public class ExtrudeGeometry extends BufferGeometry {
    /// The three.js extrude settings, with three.js defaults.
    public static class ExtrudeOptions {
        /// Length along +Z.
        public float depth = 1f;
        /// Whether the edges are rounded.
        public boolean bevelEnabled = true;
        /// How far the bevel reaches along Z.
        public float bevelThickness = 0.2f;
        /// How far the bevel reaches out from the outline.
        public float bevelSize = 0.1f;
        /// Where the bevel starts relative to the outline.
        public float bevelOffset;
        /// Rings in each bevel.
        public int bevelSegments = 3;
        /// Rings along the depth or the path.
        public int steps = 1;
        /// Steps per curve of the shape.
        public int curveSegments = 12;
        /// A curve to sweep along instead of +Z.
        public Curve extrudePath;
    }

    /// Extrudes a shape by a depth, without bevels.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape
    ///
    /// - `depth`: the depth
    public ExtrudeGeometry(Shape shape, float depth) {
        this(Collections.singletonList(shape), noBevel(depth));
    }

    /// Extrudes a shape.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape
    ///
    /// - `options`: the settings
    public ExtrudeGeometry(Shape shape, ExtrudeOptions options) {
        this(Collections.singletonList(shape), options);
    }

    /// Extrudes shapes.
    ///
    /// #### Parameters
    ///
    /// - `shapes`: the shapes
    ///
    /// - `options`: the settings
    public ExtrudeGeometry(List<Shape> shapes, ExtrudeOptions options) {
        Builder b = new Builder();
        for (Shape s : shapes) {
            extrude(s, options, b);
        }
        setPositions(b.positions());
        setUvs(b.uvs());
        computeFlatNormals();
    }

    private static ExtrudeOptions noBevel(float depth) {
        ExtrudeOptions o = new ExtrudeOptions();
        o.depth = depth;
        o.bevelEnabled = false;
        return o;
    }

    private void computeFlatNormals() {
        float[] p = getPositions();
        float[] n = new float[p.length];
        for (int t = 0; t + 8 < p.length; t += 9) {
            float ux = p[t + 3] - p[t];
            float uy = p[t + 4] - p[t + 1];
            float uz = p[t + 5] - p[t + 2];
            float vx = p[t + 6] - p[t];
            float vy = p[t + 7] - p[t + 1];
            float vz = p[t + 8] - p[t + 2];
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l > 0f) {
                nx /= l;
                ny /= l;
                nz /= l;
            }
            for (int k = 0; k < 9; k += 3) {
                n[t + k] = nx;
                n[t + k + 1] = ny;
                n[t + k + 2] = nz;
            }
        }
        setNormals(n);
    }

    private static void extrude(Shape shape, ExtrudeOptions o, Builder b) {
        List<Vector2> outer = shape.getPoints(o.curveSegments);
        if (outer.size() < 3) {
            return;
        }
        List<List<Vector2>> holes = shape.getPointsHoles(o.curveSegments);
        // the outline counter-clockwise and the holes clockwise, so the
        // outward side of every contour is to its right
        if (ShapeUtils.isClockWise(outer)) {
            outer = reversed(outer);
        }
        List<List<Vector2>> contours = new ArrayList<List<Vector2>>();
        contours.add(outer);
        for (List<Vector2> h : holes) {
            if (h.size() >= 3) {
                contours.add(ShapeUtils.isClockWise(h) ? h : reversed(h));
            }
        }
        Curve path = o.extrudePath;
        boolean bevel = o.bevelEnabled && path == null && o.bevelSegments > 0;
        int steps = Math.max(1, o.steps);
        // each ring: z (or path parameter) and outline offset
        List<float[]> rings = new ArrayList<float[]>();
        if (bevel) {
            for (int s = 0; s < o.bevelSegments; s++) {
                double t = (double) s / o.bevelSegments * Math.PI / 2;
                rings.add(new float[] {(float) (-o.bevelThickness * Math.cos(t)),
                        (float) (o.bevelSize * Math.sin(t)) + o.bevelOffset});
            }
        }
        float body = bevel ? o.bevelSize + o.bevelOffset : 0f;
        for (int s = 0; s <= steps; s++) {
            rings.add(new float[] {o.depth * s / steps, body});
        }
        if (bevel) {
            for (int s = o.bevelSegments - 1; s >= 0; s--) {
                double t = (double) s / o.bevelSegments * Math.PI / 2;
                rings.add(new float[] {(float) (o.depth + o.bevelThickness * Math.cos(t)),
                        (float) (o.bevelSize * Math.sin(t)) + o.bevelOffset});
            }
        }
        Curve.FrenetFrames frames = path != null ? path.computeFrenetFrames(steps, false) : null;
        List<float[][]> bevelVecs = new ArrayList<float[][]>();
        for (List<Vector2> c : contours) {
            bevelVecs.add(bevelVectors(c));
        }
        int ringCount = rings.size();
        // ring r of contour c, point i: x, y, z
        float[][][] pts = new float[contours.size()][][];
        for (int c = 0; c < contours.size(); c++) {
            List<Vector2> contour = contours.get(c);
            float[][] bv = bevelVecs.get(c);
            int n = contour.size();
            pts[c] = new float[ringCount][n * 3];
            for (int r = 0; r < ringCount; r++) {
                float[] ring = rings.get(r);
                for (int i = 0; i < n; i++) {
                    float x = contour.get(i).x + bv[i][0] * ring[1];
                    float y = contour.get(i).y + bv[i][1] * ring[1];
                    float[] out = pts[c][r];
                    if (frames != null) {
                        Vector3 p = path.getPointAt((float) r / steps, new Vector3());
                        Vector3 nn = frames.normals[r];
                        Vector3 bb = frames.binormals[r];
                        out[i * 3] = p.x + nn.x * x + bb.x * y;
                        out[i * 3 + 1] = p.y + nn.y * x + bb.y * y;
                        out[i * 3 + 2] = p.z + nn.z * x + bb.z * y;
                    } else {
                        out[i * 3] = x;
                        out[i * 3 + 1] = y;
                        out[i * 3 + 2] = ring[0];
                    }
                }
            }
        }
        // caps, triangulated on the first ring's outline
        List<Vector2> capOuter = ringPoints(contours.get(0), bevelVecs.get(0), rings.get(0)[1]);
        List<List<Vector2>> capHoles = new ArrayList<List<Vector2>>();
        for (int c = 1; c < contours.size(); c++) {
            capHoles.add(ringPoints(contours.get(c), bevelVecs.get(c), rings.get(0)[1]));
        }
        List<int[]> faces = ShapeUtils.triangulateShape(capOuter, capHoles);
        for (int[] f : faces) {
            // the front faces -Z, so its triangles are reversed
            b.vertex(pts, contours, 0, f[2]);
            b.vertex(pts, contours, 0, f[1]);
            b.vertex(pts, contours, 0, f[0]);
            b.vertex(pts, contours, ringCount - 1, f[0]);
            b.vertex(pts, contours, ringCount - 1, f[1]);
            b.vertex(pts, contours, ringCount - 1, f[2]);
        }
        // sides
        for (int c = 0; c < contours.size(); c++) {
            float[][] ring = pts[c];
            int n = contours.get(c).size();
            for (int r = 0; r + 1 < ringCount; r++) {
                float v0 = (float) r / (ringCount - 1);
                float v1 = (float) (r + 1) / (ringCount - 1);
                for (int i = 0; i < n; i++) {
                    int j = (i + 1) % n;
                    float u0 = (float) i / n;
                    float u1 = (float) (i + 1) / n;
                    b.put(ring[r], i, u0, v0);
                    b.put(ring[r], j, u1, v0);
                    b.put(ring[r + 1], j, u1, v1);
                    b.put(ring[r], i, u0, v0);
                    b.put(ring[r + 1], j, u1, v1);
                    b.put(ring[r + 1], i, u0, v1);
                }
            }
        }
    }

    private static List<Vector2> ringPoints(List<Vector2> contour, float[][] bv, float offset) {
        List<Vector2> out = new ArrayList<Vector2>(contour.size());
        for (int i = 0; i < contour.size(); i++) {
            out.add(new Vector2(contour.get(i).x + bv[i][0] * offset, contour.get(i).y + bv[i][1] * offset));
        }
        return out;
    }

    private static List<Vector2> reversed(List<Vector2> pts) {
        List<Vector2> r = new ArrayList<Vector2>(pts);
        Collections.reverse(r);
        return r;
    }

    // the miter direction at each point, to the contour's right, scaled so
    // that moving by it moves both adjacent edges by one unit
    private static float[][] bevelVectors(List<Vector2> c) {
        int n = c.size();
        float[][] out = new float[n][2];
        for (int i = 0; i < n; i++) {
            Vector2 prev = c.get((i + n - 1) % n);
            Vector2 cur = c.get(i);
            Vector2 next = c.get((i + 1) % n);
            float[] n1 = rightNormal(prev, cur);
            float[] n2 = rightNormal(cur, next);
            float sx = n1[0] + n2[0];
            float sy = n1[1] + n2[1];
            float dot = 1f + n1[0] * n2[0] + n1[1] * n2[1];
            if (dot < 0.1f) {
                // a hairpin; keep the spike bounded
                dot = 0.1f;
            }
            out[i][0] = sx / dot;
            out[i][1] = sy / dot;
        }
        return out;
    }

    private static float[] rightNormal(Vector2 a, Vector2 b) {
        float dx = b.x - a.x;
        float dy = b.y - a.y;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l == 0f) {
            return new float[] {0f, 0f};
        }
        return new float[] {dy / l, -dx / l};
    }

    /// Non-indexed triangles under construction.
    private static final class Builder {
        private float[] pos = new float[1024];
        private float[] uv = new float[1024];
        private int count;

        void put(float[] ring, int i, float u, float v) {
            if ((count + 1) * 3 > pos.length) {
                float[] np = new float[pos.length * 2];
                System.arraycopy(pos, 0, np, 0, count * 3);
                pos = np;
                float[] nu = new float[uv.length * 2];
                System.arraycopy(uv, 0, nu, 0, count * 2);
                uv = nu;
            }
            System.arraycopy(ring, i * 3, pos, count * 3, 3);
            uv[count * 2] = u;
            uv[count * 2 + 1] = v;
            count++;
        }

        // a cap vertex by its index across the outline and holes; uv is x, y
        void vertex(float[][][] pts, List<List<Vector2>> contours, int ring, int index) {
            int c = 0;
            int i = index;
            while (i >= contours.get(c).size()) {
                i -= contours.get(c).size();
                c++;
            }
            put(pts[c][ring], i, 0f, 0f);
            uv[(count - 1) * 2] = pts[c][ring][i * 3];
            uv[(count - 1) * 2 + 1] = pts[c][ring][i * 3 + 1];
        }

        float[] positions() {
            float[] out = new float[count * 3];
            System.arraycopy(pos, 0, out, 0, out.length);
            return out;
        }

        float[] uvs() {
            float[] out = new float[count * 2];
            System.arraycopy(uv, 0, out, 0, out.length);
            return out;
        }
    }
}
