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
package com.codename1.spreadsheet;

import java.util.ArrayList;
import java.util.List;

/// A set of row or column numbers kept as runs: "every row from here on" is one entry and not a
/// million of them.
final class LineSet {
    // first and last of each run, in order, never touching one another
    private ArrayList<int[]> runs = new ArrayList<int[]>();

    boolean isEmpty() {
        return runs.isEmpty();
    }

    boolean contains(int line) {
        int lo = 0;
        int hi = runs.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int[] r = runs.get(mid);
            if (line < r[0]) {
                hi = mid - 1;
            } else if (line > r[1]) {
                lo = mid + 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /// The runs, first and last line of each, in order; not to be changed.
    List<int[]> runs() {
        return runs;
    }

    /// One past the last line, 0 for none.
    int extent() {
        return runs.isEmpty() ? 0 : runs.get(runs.size() - 1)[1] + 1;
    }

    void set(int first, int last, boolean in) {
        if (in && !runs.isEmpty()) {
            // a file names its lines in order, each one past the last
            int[] end = runs.get(runs.size() - 1);
            if (first > end[1]) {
                if (first == end[1] + 1) {
                    end[1] = last;
                } else {
                    runs.add(new int[] {first, last});
                }
                return;
            }
        }
        ArrayList<int[]> next = new ArrayList<int[]>(runs.size() + 1);
        int from = first;
        int to = last;
        boolean placed = !in;
        for (int[] r : runs) {
            if (in && r[1] >= first - 1 && r[0] <= last + 1) {
                from = Math.min(from, r[0]);
                to = Math.max(to, r[1]);
                continue;
            }
            if (!placed && r[0] > last) {
                next.add(new int[] {from, to});
                placed = true;
            }
            if (!in && r[1] >= first && r[0] <= last) {
                if (r[0] < first) {
                    next.add(new int[] {r[0], first - 1});
                }
                if (r[1] > last) {
                    next.add(new int[] {last + 1, r[1]});
                }
            } else {
                next.add(r);
            }
        }
        if (!placed) {
            next.add(new int[] {from, to});
        }
        runs = next;
    }

    /// Moves the lines for `delta` lines put in at `at`, or -`delta` of them taken out.
    void shift(int at, int delta, int max) {
        if (runs.isEmpty()) {
            return;
        }
        ArrayList<int[]> old = runs;
        if (delta < 0) {
            set(at, at - delta - 1, false);
            old = runs;
        }
        runs = new ArrayList<int[]>(old.size() + 1);
        for (int[] r : old) {
            if (r[0] < at && r[1] >= at) {
                // lines put into the middle of a run are not of it
                set(r[0], at - 1, true);
                place((long) at + delta, (long) r[1] + delta, max);
            } else if (r[0] >= at) {
                place((long) r[0] + delta, (long) r[1] + delta, max);
            } else {
                set(r[0], r[1], true);
            }
        }
    }

    private void place(long first, long last, int max) {
        if (first <= max) {
            set((int) first, (int) Math.min(last, max), true);
        }
    }
}
