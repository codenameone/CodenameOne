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

package com.codename1.gaming.platformer;

/// 16.16 fixed-point arithmetic for the platformer simulation.
///
/// Every position, speed and size the simulation keeps is an `int` holding a value
/// scaled by `ONE` (65536). Integer arithmetic gives the same answer on every CPU,
/// every runtime and on the server, which is what lets a run recorded on a phone be
/// replayed bit for bit by the backend. Nothing in this package uses `float`,
/// `double` or a clock.
@com.codename1.impl.SharedWithBackend
public final class Fx {
    /// The value 1.0.
    public static final int ONE = 1 << 16;

    /// The value 0.5.
    public static final int HALF = 1 << 15;

    private Fx() {
    }

    /// Converts a whole number to fixed point.
    ///
    /// #### Parameters
    ///
    /// - `i`: the whole number
    ///
    /// #### Returns
    ///
    /// `i` scaled by `ONE`
    public static int of(int i) {
        return i << 16;
    }

    /// Builds a fixed-point value from a fraction, `num / den`, without floating point.
    ///
    /// #### Parameters
    ///
    /// - `num`: the numerator
    /// - `den`: the denominator, never zero
    ///
    /// #### Returns
    ///
    /// the fraction in fixed point
    public static int ratio(int num, int den) {
        if (den == 0) {
            // Thrown explicitly: a raw zero divide answers 0 on arm64 and kills
            // the process on x86-64 under ParparVM, never ArithmeticException.
            throw new ArithmeticException("division by zero");
        }
        return (int) (((long) num << 16) / den);
    }

    /// Multiplies two fixed-point values.
    ///
    /// #### Parameters
    ///
    /// - `a`: the first factor
    /// - `b`: the second factor
    ///
    /// #### Returns
    ///
    /// `a * b` in fixed point
    public static int mul(int a, int b) {
        return (int) (((long) a * b) >> 16);
    }

    /// Divides two fixed-point values.
    ///
    /// #### Parameters
    ///
    /// - `a`: the dividend
    /// - `b`: the divisor, never zero
    ///
    /// #### Returns
    ///
    /// `a / b` in fixed point
    public static int div(int a, int b) {
        if (b == 0) {
            // Thrown explicitly: a raw zero divide answers 0 on arm64 and kills
            // the process on x86-64 under ParparVM, never ArithmeticException.
            throw new ArithmeticException("division by zero");
        }
        return (int) (((long) a << 16) / b);
    }

    /// The largest whole number not greater than a fixed-point value.
    ///
    /// #### Parameters
    ///
    /// - `a`: a fixed-point value
    ///
    /// #### Returns
    ///
    /// the floor of `a` as a whole number
    public static int floor(int a) {
        return a >> 16;
    }

    /// Integer division that rounds toward negative infinity, as a tile index needs
    /// for a coordinate left of or above the map.
    ///
    /// #### Parameters
    ///
    /// - `a`: the dividend
    /// - `b`: the divisor, never zero
    ///
    /// #### Returns
    ///
    /// the floor of `a / b`
    public static int floorDiv(int a, int b) {
        if (b <= 0) {
            throw new ArithmeticException("divisor must be positive");
        }
        int q = a / b;
        if (q * b != a && a < 0) {
            q--;
        }
        return q;
    }

    /// Clamps a value into a range.
    ///
    /// #### Parameters
    ///
    /// - `v`: the value
    /// - `lo`: the lower bound
    /// - `hi`: the upper bound
    ///
    /// #### Returns
    ///
    /// `v` limited to `[lo, hi]`
    public static int clamp(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        return v > hi ? hi : v;
    }

    /// Moves a value toward a target by at most a step.
    ///
    /// #### Parameters
    ///
    /// - `v`: the current value
    /// - `target`: the value to approach
    /// - `step`: the largest change allowed, not negative
    ///
    /// #### Returns
    ///
    /// the new value
    public static int approach(int v, int target, int step) {
        if (v < target) {
            return v + step > target ? target : v + step;
        }
        return v - step < target ? target : v - step;
    }

    /// Parses a decimal such as `"2.75"` or `"-0.5"` into fixed point, exactly and
    /// without floating point, so a level file reads the same everywhere.
    ///
    /// #### Parameters
    ///
    /// - `s`: the decimal text
    ///
    /// #### Returns
    ///
    /// the value in fixed point
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: if `s` is not a decimal number
    public static int parse(String s) {
        int len = s.length();
        int i = 0;
        boolean neg = false;
        if (i < len && (s.charAt(i) == '-' || s.charAt(i) == '+')) {
            neg = s.charAt(i) == '-';
            i++;
        }
        long whole = 0;
        int digits = 0;
        while (i < len && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
            whole = whole * 10 + (s.charAt(i) - '0');
            if (whole > 32768) {
                throw new IllegalArgumentException("Out of fixed-point range: " + s);
            }
            i++;
            digits++;
        }
        long frac = 0;
        long scale = 1;
        if (i < len && s.charAt(i) == '.') {
            i++;
            while (i < len && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
                if (scale < 1000000000L) {
                    frac = frac * 10 + (s.charAt(i) - '0');
                    scale *= 10;
                }
                i++;
                digits++;
            }
        }
        if (digits == 0 || i != len) {
            throw new IllegalArgumentException("Not a number: " + s);
        }
        long v = (whole << 16) + (frac << 16) / scale;
        // -32768 is the one value of that magnitude that fits.
        if (v > (neg ? 0x80000000L : 0x7fffffffL)) {
            throw new IllegalArgumentException("Out of fixed-point range: " + s);
        }
        return (int) (neg ? -v : v);
    }

    /// Formats a fixed-point value as a decimal with up to four places, the inverse
    /// of `parse` to the precision a level file needs.
    ///
    /// #### Parameters
    ///
    /// - `v`: the fixed-point value
    ///
    /// #### Returns
    ///
    /// decimal text
    public static String format(int v) {
        StringBuilder sb = new StringBuilder();
        long a = v;
        if (a < 0) {
            sb.append('-');
            a = -a;
        }
        sb.append(a >> 16);
        long frac = ((a & 0xffff) * 10000 + 0x8000) >> 16;
        if (frac >= 10000) {
            frac = 9999;
        }
        if (frac != 0) {
            sb.append('.');
            String f = String.valueOf(10000 + frac).substring(1);
            int end = f.length();
            while (end > 1 && f.charAt(end - 1) == '0') {
                end--;
            }
            sb.append(f.substring(0, end));
        }
        return sb.toString();
    }
}
