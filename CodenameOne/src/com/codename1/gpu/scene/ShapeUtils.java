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
import java.util.List;

/// Polygon helpers, as three.js `ShapeUtils`: signed area, winding, and
/// triangulation of an outline with holes.
public final class ShapeUtils {
    private ShapeUtils() {
    }

    /// Returns the signed area; positive when counter-clockwise.
    ///
    /// #### Parameters
    ///
    /// - `contour`: the points
    ///
    /// #### Returns
    ///
    /// the area
    public static float area(List<Vector2> contour) {
        int n = contour.size();
        if (n == 0) {
            return 0f;
        }
        // relative to the first point and in double, so a contour far from
        // the origin keeps its sign
        double ox = contour.get(0).x;
        double oy = contour.get(0).y;
        double a = 0;
        for (int p = n - 1, q = 0; q < n; p = q++) {
            double px = contour.get(p).x - ox;
            double py = contour.get(p).y - oy;
            double qx = contour.get(q).x - ox;
            double qy = contour.get(q).y - oy;
            a += px * qy - qx * py;
        }
        return (float) (a * 0.5);
    }

    /// Returns whether a contour winds clockwise.
    ///
    /// #### Parameters
    ///
    /// - `pts`: the points
    ///
    /// #### Returns
    ///
    /// true if clockwise
    public static boolean isClockWise(List<Vector2> pts) {
        return area(pts) < 0f;
    }

    /// Triangulates an outline with holes. Vertices are numbered as the
    /// outline followed by each hole in turn; each face is three such
    /// indices, counter-clockwise.
    ///
    /// #### Parameters
    ///
    /// - `contour`: the outline
    ///
    /// - `holes`: the holes
    ///
    /// #### Returns
    ///
    /// the faces
    public static List<int[]> triangulateShape(List<Vector2> contour, List<List<Vector2>> holes) {
        if (contour.size() < 3) {
            // no outline yet: nothing to fill, whatever holes were added
            return new ArrayList<int[]>();
        }
        int total = contour.size();
        for (List<Vector2> h : holes) {
            total += h.size();
        }
        float[] xs = new float[total];
        float[] ys = new float[total];
        int k = 0;
        for (Vector2 p : contour) {
            xs[k] = p.x;
            ys[k++] = p.y;
        }
        // the outline counter-clockwise, every hole clockwise
        List<Integer> poly = ring(0, contour.size(), !isClockWise(contour));
        List<List<Integer>> holeRings = new ArrayList<List<Integer>>();
        for (List<Vector2> h : holes) {
            int start = k;
            for (Vector2 p : h) {
                xs[k] = p.x;
                ys[k++] = p.y;
            }
            if (h.size() >= 3) {
                holeRings.add(ring(start, h.size(), isClockWise(h)));
            }
        }
        while (!holeRings.isEmpty()) {
            // the hole reaching farthest right bridges first, so its bridge
            // cannot cross the holes still waiting
            int best = 0;
            int bestVertex = 0;
            float bestX = -Float.MAX_VALUE;
            for (int h = 0; h < holeRings.size(); h++) {
                List<Integer> r = holeRings.get(h);
                for (int i = 0; i < r.size(); i++) {
                    if (xs[r.get(i)] > bestX) {
                        bestX = xs[r.get(i)];
                        best = h;
                        bestVertex = i;
                    }
                }
            }
            List<Integer> hole = holeRings.remove(best);
            poly = bridge(poly, hole, bestVertex, holeRings, xs, ys);
        }
        return earClip(poly, xs, ys);
    }

    private static List<Integer> ring(int start, int n, boolean forward) {
        List<Integer> r = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) {
            r.add(forward ? start + i : start + n - 1 - i);
        }
        return r;
    }

    private static List<Integer> bridge(List<Integer> poly, List<Integer> hole, int hv, List<List<Integer>> others,
            float[] xs, float[] ys) {
        int h = hole.get(hv);
        int join = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < poly.size(); i++) {
            int v = poly.get(i);
            float dx = xs[v] - xs[h];
            float dy = ys[v] - ys[h];
            float d = dx * dx + dy * dy;
            if (d >= bestD || crosses(poly, h, v, xs, ys) || crosses(hole, h, v, xs, ys)
                    || touchesOther(poly, h, v, xs, ys) || touchesOther(hole, h, v, xs, ys)
                    || insideRing(hole, (xs[h] + xs[v]) * 0.5f, (ys[h] + ys[v]) * 0.5f, xs, ys)) {
                // the bridge must leave the hole into the fill, never run
                // through the hole or graze another corner on its way
                continue;
            }
            boolean blocked = false;
            for (List<Integer> o : others) {
                if (crosses(o, h, v, xs, ys)) {
                    blocked = true;
                    break;
                }
            }
            if (!blocked) {
                bestD = d;
                join = i;
            }
        }
        if (join < 0) {
            // nothing visible; nearest vertex, accepting a crossing
            for (int i = 0; i < poly.size(); i++) {
                int v = poly.get(i);
                float dx = xs[v] - xs[h];
                float dy = ys[v] - ys[h];
                if (dx * dx + dy * dy < bestD) {
                    bestD = dx * dx + dy * dy;
                    join = i;
                }
            }
        }
        List<Integer> out = new ArrayList<Integer>(poly.size() + hole.size() + 2);
        for (int i = 0; i <= join; i++) {
            out.add(poly.get(i));
        }
        for (int i = 0; i <= hole.size(); i++) {
            out.add(hole.get((hv + i) % hole.size()));
        }
        for (int i = join; i < poly.size(); i++) {
            out.add(poly.get(i));
        }
        return out;
    }

    // whether a vertex of the ring other than a or b lies on segment a-b
    private static boolean touchesOther(List<Integer> r, int a, int b, float[] xs, float[] ys) {
        for (int i = 0; i < r.size(); i++) {
            int p = r.get(i);
            if (same(p, a, xs, ys) || same(p, b, xs, ys)) {
                continue;
            }
            if (cross(xs[a], ys[a], xs[b], ys[b], xs[p], ys[p]) == 0f
                    && xs[p] >= Math.min(xs[a], xs[b]) && xs[p] <= Math.max(xs[a], xs[b])
                    && ys[p] >= Math.min(ys[a], ys[b]) && ys[p] <= Math.max(ys[a], ys[b])) {
                return true;
            }
        }
        return false;
    }

    // even-odd point in polygon
    private static boolean insideRing(List<Integer> r, float x, float y, float[] xs, float[] ys) {
        boolean in = false;
        int n = r.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float xi = xs[r.get(i)];
            float yi = ys[r.get(i)];
            float xj = xs[r.get(j)];
            float yj = ys[r.get(j)];
            if (yi > y != yj > y && x < (xj - xi) * (y - yi) / (yj - yi) + xi) {
                in = !in;
            }
        }
        return in;
    }

    // whether segment a-b properly crosses an edge of the ring that does not
    // touch a or b
    private static boolean crosses(List<Integer> r, int a, int b, float[] xs, float[] ys) {
        int n = r.size();
        for (int i = 0; i < n; i++) {
            int c = r.get(i);
            int d = r.get((i + 1) % n);
            if (same(c, a, xs, ys) || same(c, b, xs, ys) || same(d, a, xs, ys) || same(d, b, xs, ys)) {
                continue;
            }
            if (segmentsCross(xs[a], ys[a], xs[b], ys[b], xs[c], ys[c], xs[d], ys[d])) {
                return true;
            }
        }
        return false;
    }

    private static boolean same(int i, int j, float[] xs, float[] ys) {
        return xs[i] == xs[j] && ys[i] == ys[j];
    }

    private static boolean segmentsCross(float ax, float ay, float bx, float by, float cx, float cy, float dx,
            float dy) {
        float d1 = cross(cx, cy, dx, dy, ax, ay);
        float d2 = cross(cx, cy, dx, dy, bx, by);
        float d3 = cross(ax, ay, bx, by, cx, cy);
        float d4 = cross(ax, ay, bx, by, dx, dy);
        return (d1 > 0 && d2 < 0 || d1 < 0 && d2 > 0) && (d3 > 0 && d4 < 0 || d3 < 0 && d4 > 0);
    }

    private static float cross(float ax, float ay, float bx, float by, float px, float py) {
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    private static List<int[]> earClip(List<Integer> poly, float[] xs, float[] ys) {
        List<int[]> out = new ArrayList<int[]>();
        List<Integer> v = new ArrayList<Integer>(poly);
        // every pass removes one vertex (an ear, or the flattest corner), so
        // the loop ends without a guard
        while (v.size() > 3) {
            int n = v.size();
            boolean clipped = false;
            for (int i = 0; i < n; i++) {
                int a = v.get((i + n - 1) % n);
                int b = v.get(i);
                int c = v.get((i + 1) % n);
                if (isEar(v, a, b, c, xs, ys)) {
                    out.add(new int[] {a, b, c});
                    v.remove(i);
                    clipped = true;
                    break;
                }
            }
            if (!clipped) {
                // degenerate or self touching input: drop the flattest corner
                int worst = 0;
                float min = Float.MAX_VALUE;
                for (int i = 0; i < n; i++) {
                    int a = v.get((i + n - 1) % n);
                    int b = v.get(i);
                    int c = v.get((i + 1) % n);
                    float area = Math.abs(cross(xs[a], ys[a], xs[b], ys[b], xs[c], ys[c]));
                    if (area < min) {
                        min = area;
                        worst = i;
                    }
                }
                int a = v.get((worst + n - 1) % n);
                int c = v.get((worst + 1) % n);
                if (cross(xs[a], ys[a], xs[v.get(worst)], ys[v.get(worst)], xs[c], ys[c]) > 0f) {
                    out.add(new int[] {a, v.get(worst), c});
                }
                v.remove(worst);
            }
        }
        if (v.size() == 3 && cross(xs[v.get(0)], ys[v.get(0)], xs[v.get(1)], ys[v.get(1)], xs[v.get(2)],
                ys[v.get(2)]) > 0f) {
            out.add(new int[] {v.get(0), v.get(1), v.get(2)});
        }
        return out;
    }

    private static boolean isEar(List<Integer> v, int a, int b, int c, float[] xs, float[] ys) {
        if (cross(xs[a], ys[a], xs[b], ys[b], xs[c], ys[c]) <= 0f) {
            return false;
        }
        for (int i = 0; i < v.size(); i++) { // NOPMD ForLoopCanBeForeach - an iterator would allocate per triangle test
            int p = v.get(i);
            if (p == a || p == b || p == c || same(p, a, xs, ys) || same(p, b, xs, ys) || same(p, c, xs, ys)) {
                continue;
            }
            if (cross(xs[a], ys[a], xs[b], ys[b], xs[p], ys[p]) >= 0f
                    && cross(xs[b], ys[b], xs[c], ys[c], xs[p], ys[p]) >= 0f
                    && cross(xs[c], ys[c], xs[a], ys[a], xs[p], ys[p]) >= 0f) {
                return false;
            }
        }
        return true;
    }
}
