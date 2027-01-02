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

import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.impl.linux.LinuxImplementation;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

/// Game benchmark, Codename One arm: N rectangles painted by a Component on the animation loop, bouncing in a 1280x800 world,
/// one small Vec garbage object per entity per step, uniform-grid AABB collision.
/// Same algorithm and metrics as the libGDX, Godot and Bevy arms beside it.
public class BenchGame extends Component {
    static final int W = 1280, H = 800, S = 4, CELL = 8, GW = 160, GH = 100;
    static final float DT = 1f / 60f;
    static final long BUDGET = 16700000L;
    static final class Vec { float x, y; Vec(float x, float y) { this.x = x; this.y = y; } }

    final int n;
    final long durNanos;
    final float[] xs, ys, vx, vy;
    final int[] cnt = new int[GW * GH + 1], order, cellOf;
    final int[] fh = new int[100001], sh = new int[100001];
    long fMax, sMax, fOver, sOver, frames, last, t0, pairs;
    boolean started;

    BenchGame(int n, int dur) {
        this.n = n;
        this.durNanos = dur * 1000000000L;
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

    static void bump(int[] h, long ns) { int b = (int) (ns / 10000L); h[b > 100000 ? 100000 : b]++; }
    static double pct(int[] h, long total, double p) {
        long want = (long) Math.ceil(total * p), acc = 0;
        for (int i = 0; i < h.length; i++) { acc += h[i]; if (acc >= want) return i / 100.0; }
        return 1000;
    }

    protected void initComponent() {
        super.initComponent();
        // cn1-rule: AnimatesForever - the one screen of a measurement, shown until the program ends
        getComponentForm().registerAnimated(this);
    }

    public boolean animate() {
        update0();
        return true;
    }

    public void paint(Graphics g) {
        g.setColor(0xffffff);
        int ox = getX(), oy = getY();
        for (int i = 0; i < n; i++) g.fillRect(ox + (int) xs[i], oy + (int) ys[i], S, S);
    }

    void update0() {
        long now = System.nanoTime();
        if (!started) {
            started = true; t0 = now; last = now;
            System.out.println("first_frame_epoch_ms=" + System.currentTimeMillis());
        } else {
            long d = now - last; last = now; frames++;
            bump(fh, d); if (d > fMax) fMax = d; if (d > BUDGET) fOver++;
        }
        step();
        long sd = System.nanoTime() - now;
        bump(sh, sd); if (sd > sMax) sMax = sd; if (sd > BUDGET) sOver++;
        if (now - t0 > durNanos) {
            System.out.println("RESULT {\"n\":" + n + ",\"frames\":" + frames + ",\"secs\":" + ((now - t0) / 1e9)
                + ",\"f_p50\":" + pct(fh, frames, 0.5) + ",\"f_p99\":" + pct(fh, frames, 0.99) + ",\"f_max\":" + (fMax / 1e6)
                + ",\"f_over\":" + fOver + ",\"s_p50\":" + pct(sh, frames + 1, 0.5) + ",\"s_p99\":" + pct(sh, frames + 1, 0.99)
                + ",\"s_max\":" + (sMax / 1e6) + ",\"s_over\":" + sOver + ",\"pairs\":" + pairs + "}");
            System.exit(0);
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
        // cnt[c] is the start of cell c; place with a moving cursor kept in order[] via a second pass
        int[] cur = cursor();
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

    int[] curBuf;
    int[] cursor() {
        if (curBuf == null) curBuf = new int[GW * GH];
        System.arraycopy(cnt, 0, curBuf, 0, GW * GH);
        return curBuf;
    }

    static int envInt(String k, int d) { String v = System.getenv(k); return v == null ? d : Integer.parseInt(v); }

    public static void main(String[] args) {
        Display.init(null);
        // Uncapped, as every other arm is configured (libGDX setForegroundFPS(0), Godot max_fps=0, Bevy
        // AutoNoVsync): the EDT otherwise sleeps out Display's frame-rate lock between cycles. BENCH_CAPPED=1
        // keeps that default pacing (about 16 ms a frame); only this arm reads it.
        if (!"1".equals(System.getenv("BENCH_CAPPED"))) Display.getInstance().setNoSleep(true);
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                int n = envInt("BENCH_N", 1000);
                int dur = envInt("BENCH_DUR", 60);
                Form f = new Form(new BorderLayout());
                BenchGame g = new BenchGame(n, dur);
                f.add(BorderLayout.CENTER, g);
                f.show();
            }
        });
        LinuxImplementation.runMainEventLoop();
    }
}
