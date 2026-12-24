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
package com.bench;

/// The simulation step of scripts/compare/game-bench (N bouncing rectangles, one small Vec per entity
/// per step, uniform-grid AABB overlap count), without a window, so ParparVM and HotSpot can be timed
/// and profiled on the same code. Prints the median and worst step and a checksum of the pair counts.
public class GameStep {
    static final int W = 1280, H = 800, S = 4, CELL = 8, GW = 160, GH = 100;
    static final float DT = 1f / 60f;
    static final class Vec { float x, y; Vec(float x, float y) { this.x = x; this.y = y; } }
    final int n;
    final float[] xs, ys, vx, vy;
    final int[] cnt = new int[GW * GH + 1], order, cellOf, curBuf = new int[GW * GH];
    long pairs;

    GameStep(int n) {
        this.n = n;
        xs = new float[n]; ys = new float[n]; vx = new float[n]; vy = new float[n];
        order = new int[n]; cellOf = new int[n];
        int seed = 12345;
        for (int i = 0; i < n; i++) {
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; xs[i] = ((seed >> 8) & 0xffff) / 65536f * W;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; ys[i] = ((seed >> 8) & 0xffff) / 65536f * H;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; vx[i] = (((seed >> 8) & 0xffff) / 65536f - 0.5f) * 240f;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; vy[i] = (((seed >> 8) & 0xffff) / 65536f - 0.5f) * 240f;
        }
    }

    void step() {
        for (int i = 0; i < n; i++) {
            Vec np = new Vec(xs[i] + vx[i] * DT, ys[i] + vy[i] * DT);
            if (np.x < 0) { np.x = -np.x; vx[i] = -vx[i]; } else if (np.x > W) { np.x = 2 * W - np.x; vx[i] = -vx[i]; }
            if (np.y < 0) { np.y = -np.y; vy[i] = -vy[i]; } else if (np.y > H) { np.y = 2 * H - np.y; vy[i] = -vy[i]; }
            xs[i] = np.x; ys[i] = np.y;
        }
        java.util.Arrays.fill(cnt, 0);
        for (int i = 0; i < n; i++) {
            int cx = (int) (xs[i] / CELL), cy = (int) (ys[i] / CELL);
            cx = cx < 0 ? 0 : (cx >= GW ? GW - 1 : cx); cy = cy < 0 ? 0 : (cy >= GH ? GH - 1 : cy);
            int c = cy * GW + cx; cellOf[i] = c; cnt[c + 1]++;
        }
        for (int c = 0; c < GW * GH; c++) cnt[c + 1] += cnt[c];
        System.arraycopy(cnt, 0, curBuf, 0, GW * GH);
        int[] cur = curBuf;
        for (int i = 0; i < n; i++) order[cur[cellOf[i]]++] = i;
        long p = 0;
        for (int i = 0; i < n; i++) {
            int c = cellOf[i], cx = c % GW, cy = c / GW;
            for (int k = 0; k < 5; k++) {
                int nx = cx + (k == 0 ? 0 : (k == 1 ? 1 : k - 3)), ny = cy + (k < 2 ? 0 : 1);
                if (nx < 0 || nx >= GW || ny >= GH) continue;
                int nc = ny * GW + nx;
                for (int q = cnt[nc]; q < cnt[nc + 1]; q++) {
                    int j = order[q];
                    if (k == 0 && j <= i) continue;
                    float dx = xs[i] - xs[j], dy = ys[i] - ys[j];
                    if (dx < S && dx > -S && dy < S && dy > -S) p++;
                }
            }
        }
        pairs = p;
    }

    public static void main(String[] args) {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 20000;
        int steps = args.length > 1 ? Integer.parseInt(args[1]) : 3000;
        GameStep g = new GameStep(n);
        for (int i = 0; i < 300; i++) g.step();
        long[] t = new long[steps];
        long sum = 0;
        for (int i = 0; i < steps; i++) {
            long a = System.nanoTime();
            g.step();
            t[i] = System.nanoTime() - a;
            sum += g.pairs;
        }
        java.util.Arrays.sort(t);
        System.out.println("GAMESTEP n=" + n + " median_us=" + (t[steps / 2] / 1000) + " p99_us=" + (t[steps * 99 / 100] / 1000)
            + " max_us=" + (t[steps - 1] / 1000) + " checksum=" + sum);
    }
}
