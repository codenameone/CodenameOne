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

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

/// Game benchmark, libGDX (LWJGL3, JVM) arm: same world, algorithm and metrics as the others.
public class BenchGame extends ApplicationAdapter {
    static final int W = 1280, H = 800, S = 4, CELL = 8, GW = 160, GH = 100;
    static final float DT = 1f / 60f;
    static final long BUDGET = 16700000L;
    static final class Vec { float x, y; Vec(float x, float y) { this.x = x; this.y = y; } }

    int n, dur;
    float[] xs, ys, vx, vy;
    int[] cnt = new int[GW * GH + 1], cur = new int[GW * GH], order, cellOf;
    int[] fh = new int[100001], sh = new int[100001];
    long fMax, sMax, fOver, sOver, frames, last, t0, pairs, gcOver, gcCount, gcMs;
    boolean started;
    SpriteBatch batch; Texture tex; OrthographicCamera cam;

    public void create() {
        n = envInt("BENCH_N", 1000); dur = envInt("BENCH_DUR", 60);
        xs = new float[n]; ys = new float[n]; vx = new float[n]; vy = new float[n];
        order = new int[n]; cellOf = new int[n];
        int seed = 12345;
        for (int i = 0; i < n; i++) {
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; xs[i] = ((seed >> 8) & 0xffff) / 65536f * W;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; ys[i] = ((seed >> 8) & 0xffff) / 65536f * H;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; vx[i] = (((seed >> 8) & 0xffff) / 65536f - 0.5f) * 240f;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff; vy[i] = (((seed >> 8) & 0xffff) / 65536f - 0.5f) * 240f;
        }
        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888); pm.setColor(1, 1, 1, 1); pm.fill();
        tex = new Texture(pm); pm.dispose();
        batch = new SpriteBatch(8191);
        cam = new OrthographicCamera(W, H); cam.setToOrtho(true, W, H);
        batch.setProjectionMatrix(cam.combined);
    }

    static int envInt(String k, int d) { String v = System.getenv(k); return v == null ? d : Integer.parseInt(v); }
    static void bump(int[] h, long ns) { int b = (int) (ns / 10000L); h[b > 100000 ? 100000 : b]++; }
    static double pct(int[] h, long total, double p) {
        long want = (long) Math.ceil(total * p), acc = 0;
        for (int i = 0; i < h.length; i++) { acc += h[i]; if (acc >= want) return i / 100.0; }
        return 1000;
    }
    long gcCountNow() { long c = 0; for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) c += b.getCollectionCount(); return c; }
    long gcMsNow() { long c = 0; for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) c += b.getCollectionTime(); return c; }

    public void render() {
        long now = System.nanoTime();
        long gcBefore = gcCountNow();
        if (!started) {
            started = true; t0 = now; last = now;
            System.out.println("first_frame_epoch_ms=" + System.currentTimeMillis());
        } else {
            long d = now - last; last = now; frames++;
            bump(fh, d); if (d > fMax) fMax = d; if (d > BUDGET) { fOver++; if (gcCountNow() != lastGc) gcOver++; }
        }
        lastGc = gcCountNow();
        step();
        long sd = System.nanoTime() - now;
        bump(sh, sd); if (sd > sMax) sMax = sd; if (sd > BUDGET) sOver++;
        Gdx.gl.glClearColor(0, 0, 0, 1); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        batch.begin();
        for (int i = 0; i < n; i++) batch.draw(tex, xs[i], ys[i], S, S);
        batch.end();
        if (now - t0 > dur * 1000000000L) {
            System.out.println("RESULT {\"n\":" + n + ",\"frames\":" + frames + ",\"secs\":" + ((now - t0) / 1e9)
                + ",\"f_p50\":" + pct(fh, frames, 0.5) + ",\"f_p99\":" + pct(fh, frames, 0.99) + ",\"f_max\":" + (fMax / 1e6)
                + ",\"f_over\":" + fOver + ",\"s_p50\":" + pct(sh, frames + 1, 0.5) + ",\"s_p99\":" + pct(sh, frames + 1, 0.99)
                + ",\"s_max\":" + (sMax / 1e6) + ",\"s_over\":" + sOver + ",\"pairs\":" + pairs
                + ",\"gc_count\":" + gcCountNow() + ",\"gc_ms\":" + gcMsNow() + ",\"gc_over\":" + gcOver + "}");
            System.exit(0);
        }
    }
    long lastGc;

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
        System.arraycopy(cnt, 0, cur, 0, GW * GH);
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

    public static void main(String[] a) {
        Lwjgl3ApplicationConfiguration c = new Lwjgl3ApplicationConfiguration();
        c.setWindowedMode(W, H); c.useVsync(false); c.setForegroundFPS(0); c.setIdleFPS(0); c.setTitle("bench");
        new Lwjgl3Application(new BenchGame(), c);
    }
}
