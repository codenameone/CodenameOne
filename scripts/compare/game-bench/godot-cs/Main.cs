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

package orders;

// Game benchmark, Godot 4 (C#) arm: the GDScript arm (../godot/main.gd) line for line,
// same world, algorithm and metrics. Vec is a class, so each step allocates one small
// heap object per entity for the .NET GC, as the other arms with a heap do.
using System;
using Godot;

public partial class Main : Node2D
{
    const int W = 1280, H = 800, GW = 160, GH = 100, BUDGET = 16700;
    const float S = 4.0f, CELL = 8.0f, DT = 1.0f / 60.0f;

    sealed class Vec
    {
        public float X, Y;
        public Vec(float a, float b) { X = a; Y = b; }
    }

    int n = 1000, dur = 60;
    float[] xs, ys, vx, vy;
    int[] cnt, cur, order, cellOf;
    long[] fh = new long[100001], sh = new long[100001];
    long fMax, sMax, last, t0;
    int fOver, sOver, frames, pairs;
    bool started;

    public override void _Ready()
    {
        var e = System.Environment.GetEnvironmentVariable("BENCH_N");
        if (e != null) n = int.Parse(e);
        e = System.Environment.GetEnvironmentVariable("BENCH_DUR");
        if (e != null) dur = int.Parse(e);
        xs = new float[n]; ys = new float[n]; vx = new float[n]; vy = new float[n];
        order = new int[n]; cellOf = new int[n]; cnt = new int[GW * GH + 1]; cur = new int[GW * GH];
        long seed = 12345;
        for (int i = 0; i < n; i++)
        {
            seed = (seed * 1103515245 + 12345) & 0x7fffffff;
            xs[i] = ((seed >> 8) & 0xffff) / 65536.0f * W;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff;
            ys[i] = ((seed >> 8) & 0xffff) / 65536.0f * H;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff;
            vx[i] = (((seed >> 8) & 0xffff) / 65536.0f - 0.5f) * 240.0f;
            seed = (seed * 1103515245 + 12345) & 0x7fffffff;
            vy[i] = (((seed >> 8) & 0xffff) / 65536.0f - 0.5f) * 240.0f;
        }
    }

    public override void _Process(double delta)
    {
        long now = (long)Time.GetTicksUsec();
        if (!started)
        {
            started = true; t0 = now; last = now;
            GD.Print("first_frame_epoch_ms=", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        }
        else
        {
            long d = now - last;
            last = now; frames++;
            fh[Math.Min(d / 10, 100000)]++;
            if (d > fMax) fMax = d;
            if (d > BUDGET) fOver++;
        }
        Step();
        long sd = (long)Time.GetTicksUsec() - now;
        sh[Math.Min(sd / 10, 100000)]++;
        if (sd > sMax) sMax = sd;
        if (sd > BUDGET) sOver++;
        QueueRedraw();
        if (now - t0 > dur * 1000000L)
        {
            var inv = System.Globalization.CultureInfo.InvariantCulture;
            GD.Print("RESULT " + string.Format(inv,
                "{{\"n\": {0}, \"frames\": {1}, \"secs\": {2}, \"f_p50\": {3}, \"f_p99\": {4}, \"f_max\": {5}, \"f_over\": {6}, "
                + "\"s_p50\": {7}, \"s_p99\": {8}, \"s_max\": {9}, \"s_over\": {10}, \"pairs\": {11}, \"gc_count\": {12}}}",
                n, frames, (now - t0) / 1e6, Pct(fh, frames, 0.5), Pct(fh, frames, 0.99), fMax / 1000.0, fOver,
                Pct(sh, frames + 1, 0.5), Pct(sh, frames + 1, 0.99), sMax / 1000.0, sOver, pairs,
                GC.CollectionCount(0)));
            GetTree().Quit();
        }
    }

    static double Pct(long[] h, int total, double p)
    {
        long want = (long)Math.Ceiling(total * p), acc = 0;
        for (int i = 0; i < h.Length; i++)
        {
            acc += h[i];
            if (acc >= want) return i / 100.0;
        }
        return 1000.0;
    }

    void Step()
    {
        for (int i = 0; i < n; i++)
        {
            var np = new Vec(xs[i] + vx[i] * DT, ys[i] + vy[i] * DT);
            if (np.X < 0) { np.X = -np.X; vx[i] = -vx[i]; }
            else if (np.X > W) { np.X = 2 * W - np.X; vx[i] = -vx[i]; }
            if (np.Y < 0) { np.Y = -np.Y; vy[i] = -vy[i]; }
            else if (np.Y > H) { np.Y = 2 * H - np.Y; vy[i] = -vy[i]; }
            xs[i] = np.X; ys[i] = np.Y;
        }
        Array.Clear(cnt, 0, cnt.Length);
        for (int i = 0; i < n; i++)
        {
            int cx = Math.Clamp((int)(xs[i] / CELL), 0, GW - 1);
            int cy = Math.Clamp((int)(ys[i] / CELL), 0, GH - 1);
            int c = cy * GW + cx;
            cellOf[i] = c;
            cnt[c + 1]++;
        }
        for (int c = 0; c < GW * GH; c++) cnt[c + 1] += cnt[c];
        for (int c = 0; c < GW * GH; c++) cur[c] = cnt[c];
        for (int i = 0; i < n; i++)
        {
            int c = cellOf[i];
            order[cur[c]] = i;
            cur[c]++;
        }
        int p = 0;
        for (int i = 0; i < n; i++)
        {
            int c = cellOf[i], cx = c % GW, cy = c / GW;
            for (int k = 0; k < 5; k++)
            {
                int nx = cx + (k == 0 ? 0 : (k == 1 ? 1 : k - 3));
                int ny = cy + (k < 2 ? 0 : 1);
                if (nx < 0 || nx >= GW || ny >= GH) continue;
                int nc = ny * GW + nx;
                for (int q = cnt[nc]; q < cnt[nc + 1]; q++)
                {
                    int j = order[q];
                    if (k == 0 && j <= i) continue;
                    float dx = xs[i] - xs[j], dy = ys[i] - ys[j];
                    if (dx < S && dx > -S && dy < S && dy > -S) p++;
                }
            }
        }
        pairs = p;
    }

    public override void _Draw()
    {
        for (int i = 0; i < n; i++) DrawRect(new Rect2(xs[i], ys[i], S, S), Colors.White);
    }
}
