/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.poker;

import java.util.ArrayList;
import java.util.List;

/// The battle royale's rules: the "storm" (blinds that climb every few
/// hands, faster as the field shrinks) and seating, which breaks tables as
/// players bust and moves them until one final table is left.
public final class RoyaleRules {
    /// Seats at a table.
    public static final int TABLE_SIZE = 6;

    private RoyaleRules() {
    }

    /// The blinds for a level, starting at 0: each level is about 1.5 times
    /// the last, rounded to a friendly chip, with an ante from level 4.
    public static BlindLevel level(int index, int startingBigBlind) {
        double bb = startingBigBlind;
        for (int i = 0; i < index; i++) {
            bb *= 1.5;
        }
        int big = roundChip((int) Math.round(bb));
        int small = Math.max(1, big / 2);
        int ante = index >= 4 ? Math.max(1, big / 8) : 0;
        return new BlindLevel(small, big, ante);
    }

    /// The storm level after this many hands with this many players left
    /// out of `field`. Levels come every 6 hands, and every 4 once half the
    /// field is gone, so the game ends in a phone-sized session.
    public static int stormLevel(int handsPlayed, int playersLeft, int field) {
        if (playersLeft * 2 > field) {
            return handsPlayed / 6;
        }
        return handsPlayed / 4;
    }

    /// Tables needed for this many players.
    public static int tablesFor(int players) {
        return (players + TABLE_SIZE - 1) / TABLE_SIZE;
    }

    /// Seats players across the fewest tables, as evenly as possible.
    /// Players are given by id; the result holds one list per table.
    public static List<List<String>> seat(List<String> players) {
        int tables = tablesFor(players.size());
        List<List<String>> out = new ArrayList<List<String>>();
        for (int t = 0; t < tables; t++) {
            out.add(new ArrayList<String>());
        }
        for (int i = 0; i < players.size(); i++) {
            out.get(i % tables).add(players.get(i));
        }
        return out;
    }

    /// Moves needed to rebalance tables between hands, from table to table.
    /// When the players fit at one table fewer, the shortest table is
    /// broken up and its players go to the tables with the most room;
    /// otherwise players move from the fullest table to the shortest until
    /// no two tables differ by more than one.
    public static List<int[]> rebalance(int[] counts) {
        int[] c = counts.clone();
        List<int[]> moves = new ArrayList<int[]>();
        int total = 0;
        int live = 0;
        for (int x : c) {
            total += x;
            if (x > 0) {
                live++;
            }
        }
        if (live > 1 && tablesFor(total) < live) {
            int breakAt = shortest(c);
            while (c[breakAt] > 0) {
                int to = -1;
                for (int i = 0; i < c.length; i++) {
                    if (i != breakAt && c[i] > 0 && c[i] < TABLE_SIZE && (to < 0 || c[i] < c[to])) {
                        to = i;
                    }
                }
                c[breakAt]--;
                c[to]++;
                moves.add(new int[] {breakAt, to});
            }
        }
        while (true) {
            int hi = -1;
            int lo = -1;
            for (int i = 0; i < c.length; i++) {
                if (c[i] == 0) {
                    continue;
                }
                if (hi < 0 || c[i] > c[hi]) {
                    hi = i;
                }
                if (lo < 0 || c[i] < c[lo]) {
                    lo = i;
                }
            }
            if (hi < 0 || c[hi] - c[lo] <= 1) {
                return moves;
            }
            c[hi]--;
            c[lo]++;
            moves.add(new int[] {hi, lo});
        }
    }

    private static int shortest(int[] c) {
        int s = -1;
        for (int i = 0; i < c.length; i++) {
            if (c[i] > 0 && (s < 0 || c[i] < c[s])) {
                s = i;
            }
        }
        return s;
    }

    private static int roundChip(int v) {
        if (v < 10) {
            return Math.max(2, v);
        }
        int step = v < 100 ? 5 : v < 1000 ? 25 : v < 10000 ? 100 : 1000;
        return (v + step / 2) / step * step;
    }
}
