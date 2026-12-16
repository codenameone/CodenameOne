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

class HandEvaluatorTest {
    private static int eval(String cards) {
        return HandEvaluator.evaluate(Card.parseAll(cards));
    }

    private static HandCategory cat(String cards) {
        return HandEvaluator.category(eval(cards));
    }

    @Test
    void categories() {
        assertEquals(HandCategory.HIGH_CARD, cat("As Kd 9c 7h 2s"));
        assertEquals(HandCategory.PAIR, cat("As Ad 9c 7h 2s"));
        assertEquals(HandCategory.TWO_PAIR, cat("As Ad 9c 9h 2s"));
        assertEquals(HandCategory.TRIPS, cat("As Ad Ac 7h 2s"));
        assertEquals(HandCategory.STRAIGHT, cat("Ts 9d 8c 7h 6s"));
        assertEquals(HandCategory.STRAIGHT, cat("As 2d 3c 4h 5s"));
        assertEquals(HandCategory.FLUSH, cat("As Js 9s 7s 2s"));
        assertEquals(HandCategory.FULL_HOUSE, cat("As Ad Ac 7h 7s"));
        assertEquals(HandCategory.QUADS, cat("As Ad Ac Ah 7s"));
        assertEquals(HandCategory.STRAIGHT_FLUSH, cat("9h 8h 7h 6h 5h"));
    }

    @Test
    void sevenCardsPickTheBestFive() {
        assertEquals(HandCategory.FLUSH, cat("As Ks 2s 7s 9s Ad Ac"));
        assertEquals(HandCategory.FULL_HOUSE, cat("Ks Kd Kc 7s 7d 7c 2h"));
        assertEquals(eval("Ks Kd Kc 7s 7d"), eval("Ks Kd Kc 7s 7d 7c 2h"));
    }

    @Test
    void wheelIsTheLowestStraight() {
        assertTrue(eval("6s 5d 4c 3h 2s") > eval("As 2d 3c 4h 5s"));
        assertTrue(eval("As 2d 3c 4h 5s") > eval("As Ad Ac Kh Qs"));
    }

    @Test
    void kickersBreakTies() {
        assertTrue(eval("As Ad Kc 7h 2s") > eval("As Ad Qc 7h 2s"));
        assertTrue(eval("Ks Kd 9c 9h As") > eval("Ks Kd 9c 9h Qs"));
        assertEquals(eval("As Ad Kc 7h 2s"), eval("Ah Ac Kd 7s 2c"));
        // Board plays: both use the same five.
        assertEquals(eval("2c 3d Ts Js Qs Ks As"), eval("4h 5h Ts Js Qs Ks As"));
    }
}
