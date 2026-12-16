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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class HoldemHandTest {
    /// Seats 0..2, button 0: seat 1 small blind, seat 2 big blind, seat 0
    /// first to act. Hole cards go one at a time starting left of the
    /// button: 1, 2, 0, 1, 2, 0; then the board.
    private static Deck stacked(String cards) {
        return Deck.stacked(Card.parseAll(cards));
    }

    @Test
    void blindsAndTurnOrder() {
        HoldemHand h = new HoldemHand(new int[] {1000, 1000, 1000}, 0, 5, 10, 0, new Deck(7));
        assertEquals(995, h.stack(1));
        assertEquals(990, h.stack(2));
        assertEquals(0, h.toAct());
        assertEquals(10, h.toCall());
        assertEquals(20, h.minRaiseTo());
        assertThrows(IllegalStateException.class, () -> h.act(1, ActionType.CALL, 0));
        assertThrows(IllegalArgumentException.class, () -> h.act(0, ActionType.CHECK, 0));
        assertThrows(IllegalArgumentException.class, () -> h.act(0, ActionType.RAISE, 15));
    }

    @Test
    void bigBlindGetsItsOption() {
        HoldemHand h = new HoldemHand(new int[] {1000, 1000, 1000}, 0, 5, 10, 0, new Deck(7));
        h.act(0, ActionType.CALL, 0);
        h.act(1, ActionType.CALL, 0);
        assertEquals(2, h.toAct());
        assertEquals(Street.PREFLOP, h.street());
        h.act(2, ActionType.CHECK, 0);
        assertEquals(Street.FLOP, h.street());
        assertEquals(3, h.board().length);
        assertEquals(1, h.toAct());
    }

    @Test
    void everyoneFoldsToARaise() {
        HoldemHand h = new HoldemHand(new int[] {1000, 1000, 1000}, 0, 5, 10, 0, new Deck(7));
        h.act(0, ActionType.RAISE, 30);
        h.act(1, ActionType.FOLD, 0);
        h.act(2, ActionType.FOLD, 0);
        assertTrue(h.isComplete());
        assertEquals(1015, h.stack(0));
        assertEquals(0, h.board().length);
    }

    @Test
    void headsUpButtonPostsSmallBlindAndActsFirst() {
        HoldemHand h = new HoldemHand(new int[] {500, 500}, 1, 5, 10, 0, new Deck(3));
        assertEquals(495, h.stack(1));
        assertEquals(490, h.stack(0));
        assertEquals(1, h.toAct());
        h.act(1, ActionType.CALL, 0);
        h.act(0, ActionType.CHECK, 0);
        assertEquals(Street.FLOP, h.street());
        assertEquals(0, h.toAct());
    }

    @Test
    void allInRunsOutTheBoardAndPaysSidePots() {
        // Deal: s1 Ac, s2 Kc, s0 2d, s1 Ad, s2 Kd, s0 7h; board 9s 8s 3c 4h Jd.
        Deck d = stacked("Ac Kc 2d Ad Kd 7h 9s 8s 3c 4h Jd");
        HoldemHand h = new HoldemHand(new int[] {1000, 200, 600}, 0, 5, 10, 0, d);
        h.act(0, ActionType.FOLD, 0);
        h.act(1, ActionType.RAISE, 200);
        // Nobody behind has chips, so seat 2 can only call.
        assertFalse(h.canRaise());
        h.act(2, ActionType.CALL, 0);
        assertTrue(h.isComplete());
        assertEquals(5, h.board().length);
        // Aces win the 400 main pot; kings get the 400 unmatched back.
        assertEquals(400, h.stack(1));
        assertEquals(400, h.stack(2));
        assertEquals(1000, h.stack(0));
    }

    @Test
    void shortAllInDoesNotReopenBetting() {
        HoldemHand h = new HoldemHand(new int[] {1000, 1000, 125}, 0, 5, 10, 0, new Deck(11));
        h.act(0, ActionType.RAISE, 100);
        h.act(1, ActionType.CALL, 0);
        // Seat 2 is all-in to 125: 25 more is less than a full raise of 90.
        h.act(2, ActionType.RAISE, 125);
        assertEquals(0, h.toAct());
        assertFalse(h.canRaise());
        assertEquals(25, h.toCall());
        h.act(0, ActionType.CALL, 0);
        assertFalse(h.canRaise());
        h.act(1, ActionType.CALL, 0);
        assertEquals(Street.FLOP, h.street());
    }

    @Test
    void chipsAreConserved() {
        for (long seed = 1; seed <= 300; seed++) {
            SeededRandom r = new SeededRandom(seed);
            int[] stacks = {800, 300, 1200, 50, 640, 0};
            int before = 0;
            for (int s : stacks) {
                before += s;
            }
            HoldemHand h = new HoldemHand(stacks, (int) (seed % 5), 10, 20, 2, new Deck(r));
            int guard = 0;
            while (!h.isComplete()) {
                randomLegal(h, r);
                assertTrue(++guard < 200, "hand did not end");
            }
            int after = 0;
            for (int i = 0; i < stacks.length; i++) {
                after += h.stack(i);
            }
            assertEquals(before, after, "seed " + seed);
        }
    }

    @Test
    void sameSeedSameHand() {
        HoldemHand a = new HoldemHand(new int[] {100, 100, 100}, 0, 1, 2, 0, new Deck(42));
        HoldemHand b = new HoldemHand(new int[] {100, 100, 100}, 0, 1, 2, 0, new Deck(42));
        for (int i = 0; i < 3; i++) {
            assertEquals(a.hole(i)[0], b.hole(i)[0]);
            assertEquals(a.hole(i)[1], b.hole(i)[1]);
        }
    }

    static void randomLegal(HoldemHand h, SeededRandom r) {
        int seat = h.toAct();
        int roll = r.nextInt(10);
        if (h.canRaise() && roll < 3) {
            int min = h.minRaiseTo();
            int max = h.maxRaiseTo();
            h.act(seat, ActionType.RAISE, min + r.nextInt(max - min + 1));
        } else if (h.toCall() == 0) {
            h.act(seat, ActionType.CHECK, 0);
        } else if (roll < 8) {
            h.act(seat, ActionType.CALL, 0);
        } else {
            h.act(seat, ActionType.FOLD, 0);
        }
    }
}
