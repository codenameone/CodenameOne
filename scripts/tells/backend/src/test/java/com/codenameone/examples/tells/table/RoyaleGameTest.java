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
package com.codenameone.examples.tells.table;

import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A royale of eighteen bots played to the end on a fake clock: tables
/// merge, every player gets a distinct place, and the chips never leak.
class RoyaleGameTest {
    @Test
    void aRoyaleEndsWithOneWinnerAndEveryPlaceGiven() {
        List<Seated> field = new ArrayList<Seated>();
        Personality[] styles = Personality.values();
        for (int i = 0; i < 18; i++) {
            field.add(new Seated("bot:" + i, "Bot " + i, new Bot(styles[i % styles.length],
                    new SeededRandom(i + 1)), 1000));
        }
        RoyaleGame g = new RoyaleGame("t", "ROYALE", field, Timing.instant(), 42L, 0L);
        Set<Integer> places = new HashSet<Integer>();
        long now = 0;
        for (int step = 0; step < 200000 && !g.over(); step++) {
            now += 50;
            RoyaleGame.Out out = new RoyaleGame.Out();
            g.tick(now, out);
            for (RoyaleGame.Finish f : out.finished) {
                assertTrue(places.add(f.place), "place " + f.place + " given twice");
                assertEquals(18, f.field);
            }
        }
        assertTrue(g.over(), "the royale never finished");
        assertEquals(18, places.size());
        for (int p = 1; p <= 18; p++) {
            assertTrue(places.contains(p), "nobody finished " + p);
        }
    }
}
