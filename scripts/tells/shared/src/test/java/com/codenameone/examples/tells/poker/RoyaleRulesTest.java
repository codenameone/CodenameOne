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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoyaleRulesTest {
    @Test
    void seatsEvenly() {
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < 20; i++) {
            ids.add("p" + i);
        }
        List<List<String>> tables = RoyaleRules.seat(ids);
        assertEquals(4, tables.size());
        for (List<String> t : tables) {
            assertEquals(5, t.size());
        }
    }

    @Test
    void breaksATableWhenPlayersFitInFewer() {
        int[] counts = {4, 3, 5};
        List<int[]> moves = RoyaleRules.rebalance(counts);
        int[] c = counts.clone();
        for (int[] m : moves) {
            c[m[0]]--;
            c[m[1]]++;
        }
        int live = 0;
        for (int x : c) {
            assertTrue(x <= RoyaleRules.TABLE_SIZE);
            if (x > 0) {
                live++;
            }
        }
        assertEquals(2, live);
    }

    @Test
    void royaleEndsAtOneFinalTable() {
        int[] c = {6, 6, 6, 6};
        SeededRandom r = new SeededRandom(5);
        int total = 24;
        while (total > 1) {
            int t = r.nextInt(c.length);
            if (c[t] == 0) {
                continue;
            }
            c[t]--;
            total--;
            for (int[] m : RoyaleRules.rebalance(c)) {
                c[m[0]]--;
                c[m[1]]++;
            }
            int live = 0;
            for (int x : c) {
                if (x > 0) {
                    live++;
                }
            }
            assertEquals(RoyaleRules.tablesFor(total), live, "at " + total);
        }
    }

    @Test
    void blindsClimb() {
        int last = 0;
        for (int i = 0; i < 12; i++) {
            BlindLevel l = RoyaleRules.level(i, 20);
            assertTrue(l.bigBlind() > last);
            last = l.bigBlind();
        }
        assertEquals(20, RoyaleRules.level(0, 20).bigBlind());
        assertEquals(0, RoyaleRules.level(0, 20).ante());
    }
}
