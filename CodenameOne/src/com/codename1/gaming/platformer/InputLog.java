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

/// A recorded run: one `Input` value per tick, run-length encoded.
///
/// A player rarely changes buttons, so a minute of play (3600 ticks) is typically a
/// few hundred bytes of text. The text form, `bits*count` pairs in hexadecimal
/// separated by commas (`"2*3c,12*8,2*40"`), is what the app uploads and the server
/// replays with `Replay`.
@com.codename1.impl.SharedWithBackend
public final class InputLog {
    private int[] values = new int[16];
    private int[] counts = new int[16];
    private int runs;
    private int length;
    // Where get() last found a tick, so reading a log tick by tick is linear;
    // runs before the cursor never change once written.
    private int cursorRun;
    private int cursorStart;

    /// Appends one tick.
    ///
    /// #### Parameters
    ///
    /// - `bits`: the tick's `Input` bits
    public void add(int bits) {
        int b = bits & Input.ALL;
        if (runs > 0 && values[runs - 1] == b) {
            counts[runs - 1]++;
        } else {
            if (runs == values.length) {
                int[] nv = new int[runs * 2];
                int[] nc = new int[runs * 2];
                System.arraycopy(values, 0, nv, 0, runs);
                System.arraycopy(counts, 0, nc, 0, runs);
                values = nv;
                counts = nc;
            }
            values[runs] = b;
            counts[runs] = 1;
            runs++;
        }
        length++;
    }

    /// The number of ticks recorded.
    ///
    /// #### Returns
    ///
    /// the tick count
    public int length() {
        return length;
    }

    /// The input at a tick.
    ///
    /// #### Parameters
    ///
    /// - `tick`: a tick in `[0, length())`
    ///
    /// #### Returns
    ///
    /// the `Input` bits
    public int get(int tick) {
        int i = 0;
        int start = 0;
        if (tick >= cursorStart && cursorRun < runs) {
            i = cursorRun;
            start = cursorStart;
        }
        for (; i < runs; i++) {
            if (tick >= start && tick - start < counts[i]) {
                cursorRun = i;
                cursorStart = start;
                return values[i];
            }
            start += counts[i];
        }
        throw new IndexOutOfBoundsException("tick " + tick + " of " + length);
    }

    /// Expands the log into one value per tick.
    ///
    /// #### Returns
    ///
    /// a new array of `length()` values
    public int[] toArray() {
        int[] out = new int[length];
        int p = 0;
        for (int i = 0; i < runs; i++) {
            for (int k = 0; k < counts[i]; k++) {
                out[p++] = values[i];
            }
        }
        return out;
    }

    /// The compact text form.
    ///
    /// #### Returns
    ///
    /// the encoded log
    public String encode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < runs; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Integer.toHexString(values[i])).append('*').append(Integer.toHexString(counts[i]));
        }
        return sb.toString();
    }

    /// Reads the text form.
    ///
    /// #### Parameters
    ///
    /// - `text`: an encoded log
    /// - `maxTicks`: the longest log accepted, so a hostile upload cannot claim
    ///   billions of ticks
    ///
    /// #### Returns
    ///
    /// the log
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on malformed text or a log over `maxTicks`
    public static InputLog decode(String text, int maxTicks) {
        InputLog log = new InputLog();
        if (text.length() == 0) {
            return log;
        }
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf(',', start);
            if (end < 0) {
                end = text.length();
            }
            int star = text.indexOf('*', start);
            if (star < 0 || star > end) {
                throw new IllegalArgumentException("Bad run at " + start);
            }
            int bits = parseHex(text, start, star);
            int count = parseHex(text, star + 1, end);
            if (count <= 0 || (bits & ~Input.ALL) != 0 || (long) log.length + count > maxTicks) {
                throw new IllegalArgumentException("Bad run at " + start);
            }
            for (int k = 0; k < count; k++) {
                log.add(bits);
            }
            start = end + 1;
        }
        return log;
    }

    private static int parseHex(String s, int from, int to) {
        // Eight digits: encode() writes counts with Integer.toHexString.
        if (to <= from || to - from > 8) {
            throw new IllegalArgumentException("Bad number at " + from);
        }
        long v = 0;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            int d;
            if (c >= '0' && c <= '9') {
                d = c - '0';
            } else if (c >= 'a' && c <= 'f') {
                d = c - 'a' + 10;
            } else {
                throw new IllegalArgumentException("Bad digit at " + i);
            }
            v = v * 16 + d;
        }
        if (v > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Bad number at " + from);
        }
        return (int) v;
    }
}
