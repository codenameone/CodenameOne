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

/*
 * Host control for the game bench's simulation-step tail: no runtime, no collector, no
 * allocation. Each frame runs a fixed-work "step" shaped like the benchmark's (a float loop
 * over 20,000 entities, repeated to take about the Codename One step's 1.3 ms), then busy
 * "paint", then sleeps out the rest of the frame. Whatever tail this prints, the host
 * produced by itself.
 *
 *   step-control [secs] [paint ms] [frame ms]
 *
 * The defaults, 12 ms of paint in a 17 ms frame, are roughly the Codename One arm's EDT at
 * its default frame-rate lock. A frame of 0 never sleeps: 26 ms of paint and a frame of 0
 * is the uncapped arm at 20,000 entities, whose EDT paints in software and is never idle.
 *
 * It also records the thread's CPU time inside the slowest step. A step that took hundreds
 * of milliseconds of wall time while the guest charged the same hundreds to the thread was
 * not descheduled by the guest kernel: the hypervisor took the vCPU, and a guest with a
 * zero steal column cannot see that.
 */
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#define N 20000
#define HIST 100001

static float xs[N], ys[N], vx[N], vy[N];
static int cell[N];
static int hist[HIST];
static volatile long sink;

static double clockMs(clockid_t id) {
    struct timespec t;
    clock_gettime(id, &t);
    return t.tv_sec * 1e3 + t.tv_nsec / 1e6;
}

static void step(int reps) {
    for (int r = 0; r < reps; r++) {
        for (int i = 0; i < N; i++) {
            float x = xs[i] + vx[i] * 0.016f, y = ys[i] + vy[i] * 0.016f;
            if (x < 0) { x = -x; vx[i] = -vx[i]; } else if (x > 1280) { x = 2560 - x; vx[i] = -vx[i]; }
            if (y < 0) { y = -y; vy[i] = -vy[i]; } else if (y > 800) { y = 1600 - y; vy[i] = -vy[i]; }
            xs[i] = x;
            ys[i] = y;
            cell[i] = ((int) (y / 8)) * 160 + (int) (x / 8);
        }
    }
}

int main(int argc, char** argv) {
    int secs = argc > 1 ? atoi(argv[1]) : 60;
    double paintMs = argc > 2 ? atof(argv[2]) : 12.0;
    double frameMs = argc > 3 ? atof(argv[3]) : 17.0;
    for (int i = 0; i < N; i++) {
        xs[i] = rand() % 1280; ys[i] = rand() % 800;
        vx[i] = rand() % 200 - 100; vy[i] = rand() % 200 - 100;
    }
    double t = clockMs(CLOCK_MONOTONIC);
    step(20);
    int reps = (int) (1.3 / ((clockMs(CLOCK_MONOTONIC) - t) / 20) + 0.5);
    if (reps < 1) reps = 1;
    long n = 0, over = 0;
    double mx = 0, mxCpu = 0, end = clockMs(CLOCK_MONOTONIC) + secs * 1e3;
    while (clockMs(CLOCK_MONOTONIC) < end) {
        double f0 = clockMs(CLOCK_MONOTONIC);
        double c0 = clockMs(CLOCK_THREAD_CPUTIME_ID);
        double s0 = clockMs(CLOCK_MONOTONIC);
        step(reps);
        double sd = clockMs(CLOCK_MONOTONIC) - s0;
        double cd = clockMs(CLOCK_THREAD_CPUTIME_ID) - c0;
        int b = (int) (sd * 100);
        hist[b >= HIST ? HIST - 1 : b]++;
        n++;
        if (sd > 16.7) over++;
        if (sd > mx) { mx = sd; mxCpu = cd; }
        double p0 = clockMs(CLOCK_MONOTONIC);
        while (clockMs(CLOCK_MONOTONIC) - p0 < paintMs) sink += 1;
        double rest = frameMs - (clockMs(CLOCK_MONOTONIC) - f0);
        if (rest > 0) {
            // tv_nsec must stay below one second or nanosleep fails with EINVAL; a frame
            // budget of a second or more (the third argument) would otherwise not sleep.
            long long ns = (long long) (rest * 1e6);
            struct timespec ts = {(time_t) (ns / 1000000000LL), (long) (ns % 1000000000LL)};
            nanosleep(&ts, 0);
        }
    }
    long want50 = (long) (n * 0.5 + 0.999), want99 = (long) (n * 0.99 + 0.999), acc = 0;
    double p50 = -1, p99 = -1;
    for (int i = 0; i < HIST; i++) {
        acc += hist[i];
        if (p50 < 0 && acc >= want50) p50 = i / 100.0;
        if (acc >= want99) { p99 = i / 100.0; break; }
    }
    // Read the cells once, so the compiler cannot drop the store in step() that writes them.
    for (int i = 0; i < N; i++) sink += cell[i];
    printf("CONTROL paint=%.0fms frame=%.0fms steps=%ld reps=%d s_p50=%.2f s_p99=%.2f s_max=%.2f (thread cpu in that step %.2f ms) s_over=%ld\n",
           paintMs, frameMs, n, reps, p50, p99, mx, mxCpu, over);
    return 0;
}
