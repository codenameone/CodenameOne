/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.backend;

/// What the runtime itself can report about the process: the packaged server's
/// half. ParparVM has no heap limit to report -- `Runtime.maxMemory()` answers
/// the total -- no platform thread or class registry, and a collector that runs
/// concurrently rather than in counted, timed pauses. Each of those reads NaN,
/// so its gauge is never registered and the figure is listed as unavailable,
/// never reported as zero; see [com.codename1.backend.metrics.MetricSchema].
public final class RuntimeGauges {
    /// 1 when file I/O goes through `io_uring`, 0 when it goes to the pool.
    public static final int IO_URING = 0;
    /// Calls run on an `io_uring` ring since start.
    public static final int IO_URING_OPERATIONS = 1;
    /// Calls handed to the pool since start.
    public static final int IO_POOL_OPERATIONS = 2;
    /// The pool's threads (`CN1_BACKEND_IO_THREADS`).
    public static final int IO_POOL_THREADS = 3;
    /// Pool threads running a call now.
    public static final int IO_POOL_BUSY = 4;
    /// Calls waiting for a pool thread now.
    public static final int IO_POOL_QUEUED = 5;
    /// Calls since start that found every pool thread taken.
    public static final int IO_POOL_WAITED = 6;
    /// Microseconds calls have spent queued, since start.
    public static final int IO_POOL_WAIT_MICROS = 7;
    /// File calls since start that could have run on `io_uring` and went to
    /// the pool: no ring on that host, an unsupported operation, a full queue.
    public static final int IO_URING_FALLBACKS = 8;

    private RuntimeGauges() {
    }

    public static String runtime() {
        return "native";
    }

    public static double heapLimit() {
        return Double.NaN;
    }

    public static double threadCount() {
        return Double.NaN;
    }

    public static double classCount() {
        return Double.NaN;
    }

    /// NaN rather than `availableProcessors()`, which answers a fixed 1 here.
    public static double cpuCount() {
        return Double.NaN;
    }

    /// Collection cycles since start.
    public static double gcCount() {
        return nGcStat(0);
    }

    /// Bytes allocated since start, as charged to collection cycles: an
    /// allocation made since the last cycle began is not counted yet.
    public static double gcAllocatedBytes() {
        return nGcStat(1);
    }

    private static native long nGcStat(int which);

    public static double gcTime() {
        return Double.NaN;
    }

    /// One reading of where blocking local I/O runs (`cn1_backend_offload.c`):
    /// [#IO_URING] is 1 while `io_uring` serves file calls and 0 on the thread
    /// pool; the rest are the pool's size, load and queue. NaN where this build
    /// keeps the calls on the host (no virtual threads, or Windows).
    public static double ioStat(int which) {
        long v = nIoStat(which);
        return v < 0 ? Double.NaN : v;
    }

    private static native long nIoStat(int which);
}
