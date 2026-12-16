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
package com.codenameone.examples.tells.trainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.poker.TellRead;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/// The trainer's grading against scripted faces: one that never moves, one
/// that grins at good cards, one that looks away.
class FaceTellAnalyzerTest {
    private final SeededRandom noise = new SeededRandom(1);

    private FaceSample calm() {
        return new FaceSample(0.3f + jitter(0.01f), 0.62f + jitter(0.003f), jitter(1), jitter(1), jitter(1), true);
    }

    private FaceSample grin() {
        return new FaceSample(0.75f, 0.66f, jitter(1), jitter(1), jitter(1), true);
    }

    private float jitter(float amount) {
        return (noise.nextInt(2001) - 1000) / 1000f * amount;
    }

    /// Ten samples a second for `millis`, each from `face`.
    private long feed(FaceTellAnalyzer a, long now, long millis, Supplier<FaceSample> face) {
        for (long t = 0; t < millis; t += 100) {
            a.sample(face.get(), now + t);
        }
        return now + millis;
    }

    private long calibrate(FaceTellAnalyzer a) {
        return feed(a, 0, 3000, this::calm);
    }

    @Test
    void aStillFaceGetsTopMarksAndGivesNothingAway() {
        FaceTellAnalyzer a = new FaceTellAnalyzer();
        long now = calibrate(a);
        assertTrue(a.isCalibrated());
        for (int hand = 0; hand < 12; hand++) {
            a.moment("hand " + hand, hand % 3 == 0 ? 0.9 : 0.2, now);
            now = feed(a, now, 1600, this::calm);
            now = feed(a, now, 1500, this::calm);
        }
        assertTrue(a.composure() >= 90, "composure " + a.composure());
        assertTrue(FaceTellAnalyzer.grade(a.composure()).startsWith("A"));
        assertTrue(a.read().confidence() < 0.15, "confidence " + a.read().confidence());
    }

    @Test
    void aGrinAtGoodCardsIsReadAsStrength() {
        FaceTellAnalyzer a = new FaceTellAnalyzer();
        long now = calibrate(a);
        for (int hand = 0; hand < 12; hand++) {
            final boolean good = hand % 2 == 0;
            a.moment("hand " + hand, good ? 0.9 : 0.15, now);
            now = feed(a, now, 1600, good ? this::grin : this::calm);
            now = feed(a, now, 1500, this::calm);
        }
        assertTrue(a.composure() < 60, "composure " + a.composure());
        // One more grin: the bots should now believe the cards are strong.
        a.moment("pocket aces", 0.95, now);
        now = feed(a, now, 1600, this::grin);
        a.sample(calm(), now + 100);
        TellRead r = a.read();
        assertTrue(r.strength() > 0.7, "strength " + r.strength());
        assertTrue(r.confidence() > 0.4, "confidence " + r.confidence());
    }

    @Test
    void lookingAwayAtTheBigMomentIsATell() {
        FaceTellAnalyzer a = new FaceTellAnalyzer();
        long now = calibrate(a);
        a.moment("the river", 0.5, now);
        now = feed(a, now, 1600, () -> FaceSample.ABSENT);
        a.sample(calm(), now);
        assertTrue(a.composure() < 100, "composure " + a.composure());
        feed(a, now, 2500, () -> FaceSample.ABSENT);
        assertTrue(a.isLookingAway());
    }

    @Test
    void noReadBeforeTheBaselineIsLearned() {
        FaceTellAnalyzer a = new FaceTellAnalyzer();
        assertFalse(a.isCalibrated());
        a.moment("too soon", 0.9, 0);
        feed(a, 0, 1600, () -> new FaceSample(0.9f, 0.7f, 20, 0, 0, true));
        assertEquals(0, a.reactionCount());
        assertEquals(TellRead.NONE, a.read());
    }

    @Test
    void gradesRunFromFToAPlus() {
        assertEquals("F", FaceTellAnalyzer.grade(10));
        assertEquals("C", FaceTellAnalyzer.grade(62));
        assertEquals("A+", FaceTellAnalyzer.grade(100));
    }
}
