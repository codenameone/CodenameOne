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
package com.codename1.script;

/// Python's `range`, kept lazy so `for i in range(1000000)` allocates nothing.
final class Range {
    final long start;
    final long stop;
    final long step;

    Range(long start, long stop, long step) {
        this.start = start;
        this.stop = stop;
        this.step = step;
    }

    /// How many values there are. The distance from `start` to `stop` can be twice what a
    /// long holds, so it is an unsigned number here; a count past a long is
    /// `Long.MAX_VALUE`, which [#countable] tells apart.
    long size() {
        if (step > 0 ? stop <= start : start <= stop) {
            return 0;
        }
        long last = divideUnsigned((step > 0 ? stop - start : start - stop) - 1, distance());
        return last < 0 || last == Long.MAX_VALUE ? Long.MAX_VALUE : last + 1;
    }

    /// Whether the number of values fits a long.
    boolean countable() {
        return size() < Long.MAX_VALUE;
    }

    /// Whether `v`, already known to lie between `start` and `stop`, is one of the values.
    boolean steps(long v) {
        long u = step > 0 ? v - start : start - v;
        long s = distance();
        return u - divideUnsigned(u, s) * s == 0;
    }

    /// The size of a step as an unsigned number: negating `Long.MIN_VALUE` leaves its bits
    /// as they are, and read as unsigned they are its magnitude.
    private long distance() {
        return step > 0 ? step : -step;
    }

    /// `Long.divideUnsigned`, which the device class library does not have.
    private static long divideUnsigned(long u, long s) {
        if (s < 0) {
            return u < 0 && u >= s ? 1 : 0;
        }
        if (u >= 0) {
            return u / s;
        }
        long q = ((u >>> 1) / s) << 1;
        long r = u - q * s;
        return r < 0 || r >= s ? q + 1 : q;
    }

    long get(long i) {
        return start + i * step;
    }
}
