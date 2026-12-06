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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class PotManagerTest {
    @Test
    void sidePotsForTwoShortStacks() {
        int[] in = {50, 100, 300, 300};
        List<Pot> pots = PotManager.buildPots(in, new boolean[4]);
        assertEquals(3, pots.size());
        assertEquals(200, pots.get(0).amount());
        assertArrayEquals(new int[] {0, 1, 2, 3}, pots.get(0).eligible());
        assertEquals(150, pots.get(1).amount());
        assertArrayEquals(new int[] {1, 2, 3}, pots.get(1).eligible());
        assertEquals(400, pots.get(2).amount());
        assertArrayEquals(new int[] {2, 3}, pots.get(2).eligible());
    }

    @Test
    void shortStackWinsOnlyTheMainPot() {
        int[] in = {50, 100, 300, 300};
        List<Pot> pots = PotManager.buildPots(in, new boolean[4]);
        int[] won = PotManager.award(pots, new int[] {9, 5, 3, 7}, 0);
        assertArrayEquals(new int[] {200, 0, 0, 550}, won);
    }

    @Test
    void foldedChipsStayInThePot() {
        int[] in = {400, 100, 100};
        boolean[] folded = {true, false, false};
        List<Pot> pots = PotManager.buildPots(in, folded);
        int total = 0;
        for (Pot p : pots) {
            total += p.amount();
        }
        assertEquals(600, total);
        int[] won = PotManager.award(pots, new int[] {0, 4, 2}, 0);
        assertArrayEquals(new int[] {0, 600, 0}, won);
    }

    @Test
    void oddChipGoesLeftOfTheButton() {
        // Seat 0 folded after putting in 1, so the pot is 101 for two tied seats.
        int[] in = {1, 50, 50};
        List<Pot> pots = PotManager.buildPots(in, new boolean[] {true, false, false});
        int[] won = PotManager.award(pots, new int[] {0, 5, 5}, 1);
        // Seat 2 is first left of the button and takes the odd chip.
        assertArrayEquals(new int[] {0, 50, 51}, won);
    }
}
