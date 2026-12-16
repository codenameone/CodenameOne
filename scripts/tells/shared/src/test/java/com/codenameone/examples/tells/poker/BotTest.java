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

import org.junit.jupiter.api.Test;

class BotTest {
    @Test
    void aaBeatsRandomHandMostOfTheTime() {
        double e = Equity.estimate(Card.parseAll("As Ah"), new Card[0], 1, 4000, new SeededRandom(1));
        assertTrue(e > 0.80 && e < 0.88, "AA equity " + e);
    }

    @Test
    void nutsOnTheRiverIsCertain() {
        double e = Equity.estimate(Card.parseAll("As Ks"), Card.parseAll("Qs Js Ts 2d 3c"), 3, 200, new SeededRandom(1));
        assertEquals(1.0, e, 1e-9);
    }

    @Test
    void botsFinishHandsLegally() {
        Personality[] styles = Personality.values();
        for (long seed = 1; seed <= 40; seed++) {
            SeededRandom r = new SeededRandom(seed);
            HoldemHand h = new HoldemHand(new int[] {500, 500, 500, 500}, 0, 5, 10, 0, new Deck(r));
            int guard = 0;
            while (!h.isComplete()) {
                Bot b = new Bot(styles[h.toAct() % styles.length], r);
                b.decide(h, TellRead.NONE).applyTo(h, h.toAct());
                assertTrue(++guard < 100);
            }
        }
    }

    @Test
    void anOpenBookGetsFolded() {
        // A calling station with a middling hand facing a bet folds more often against
        // someone whose face says "monster" than against a poker face.
        int foldsVsTell = 0;
        int foldsVsNone = 0;
        for (long seed = 1; seed <= 60; seed++) {
            foldsVsTell += foldsFacingBet(seed, new TellRead(1.0, 1.0));
            foldsVsNone += foldsFacingBet(seed, TellRead.NONE);
        }
        assertTrue(foldsVsTell > foldsVsNone, foldsVsTell + " vs " + foldsVsNone);
    }

    private static int foldsFacingBet(long seed, TellRead read) {
        // Seat 0 (button) raises; seat 1 is the bot with 9-8 offsuit.
        Deck d = Deck.stacked(Card.parseAll("9c 2d Qh 8d 3s Qs"));
        HoldemHand h = new HoldemHand(new int[] {1000, 1000, 1000}, 0, 5, 10, 0, d);
        h.act(0, ActionType.RAISE, 40);
        Bot b = new Bot(Personality.CALLING_STATION, new SeededRandom(seed));
        return b.decide(h, read).action() == ActionType.FOLD ? 1 : 0;
    }
}
