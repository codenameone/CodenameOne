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
package com.codenameone.examples.tells.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codenameone.examples.tells.api.ScoreBounds;
import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.HoldemHand;
import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;
import org.junit.jupiter.api.Test;

/// The table with nobody watching: a bot plays your seat on many seeds, with
/// no display, and every session is held to what the server will accept.
class TableTest {
    static final float STEP = 1f / 30;

    static Table play(int mode, long seed, float limit) {
        Table t = new Table(mode, seed);
        t.setAutopilot(new Bot(seed % 2 == 0 ? Personality.SHARK : Personality.MANIAC, new SeededRandom(seed)));
        while (!t.over && t.seconds() < limit) {
            t.advance(STEP);
        }
        return t;
    }

    @Test
    void everySessionTheTableCanProduceIsOneTheServerAccepts() {
        for (int mode = 0; mode < 3; mode++) {
            for (long seed = 1; seed <= 8; seed++) {
                Table t = play(mode, seed * 7919, 900);
                assertTrue(ScoreBounds.possible(t.score(), t.hands, t.wins, t.seconds()),
                        "mode " + mode + " seed " + seed + ": " + t.score() + " chips, " + t.hands + " hands, "
                                + t.wins + " won in " + t.seconds() + " s");
            }
        }
    }

    @Test
    void chipsAreNeverCreatedOrDestroyed() {
        Table t = new Table(Table.SOLO, 42);
        t.setAutopilot(new Bot(Personality.SHARK, new SeededRandom(3)));
        for (int i = 0; i < 30 * 300 && !t.over; i++) {
            t.advance(STEP);
            HoldemHand h = t.hand();
            if (h == null || h.isComplete()) {
                int sum = 0;
                for (int s = 0; s < Table.SEATS; s++) {
                    sum += t.stack(s);
                }
                assertEquals(ScoreBounds.MAX_CHIPS, sum, "between hands at " + t.seconds() + " s");
            }
        }
    }

    @Test
    void theDailyTableEndsAfterItsHands() {
        Table t = play(Table.DAILY, 5, 3000);
        assertTrue(t.over);
        assertTrue(t.hands <= Table.DAILY_HANDS, t.hands + " hands");
    }

    @Test
    void cashingOutEndsTheSession() {
        Table t = new Table(Table.SOLO, 11);
        t.addRebuys(2);
        assertTrue(t.score() <= ScoreBounds.STARTING_STACK);
        t.cashOut();
        assertTrue(t.over);
    }

    @Test
    void cashingOutBetweenAHandAndItsSettlementKeepsTheHandsChips() {
        // A hand completes on one tick and settles on a later one, after
        // the view's pause; a cash-out in that window once scored the
        // stack from before the hand.
        Table t = new Table(Table.SOLO, 23);
        t.setAutopilot(new Bot(Personality.MANIAC, new SeededRandom(5)));
        for (int i = 0; i < 30 * 600 && !t.over; i++) {
            t.advance(STEP);
            HoldemHand h = t.hand();
            if (h != null && h.isComplete() && h.stack(Table.YOU) != t.stack(Table.YOU)
                    && h.stack(Table.YOU) > 0) {
                int after = h.stack(Table.YOU);
                t.cashOut();
                assertTrue(t.over);
                assertEquals(after, t.score());
                return;
            }
        }
        throw new AssertionError("no hand changed your stack");
    }

    @Test
    void theSameSeedDealsTheSameSession() {
        Table a = play(Table.DAILY, 99, 600);
        Table b = play(Table.DAILY, 99, 600);
        assertEquals(a.score(), b.score());
        assertEquals(a.hands, b.hands);
    }
}
