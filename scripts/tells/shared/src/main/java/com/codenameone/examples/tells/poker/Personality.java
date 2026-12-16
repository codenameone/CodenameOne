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

/// How a bot plays. Each is a pair of dials: how good a hand it needs to
/// stay in, and how often it bets instead of calling. The names are the
/// table characters' styles, not difficulty settings.
public enum Personality {
    /// Plays few hands and rarely raises.
    ROCK(0.12, 0.25, 0.02),
    /// Plays few hands and bets them hard.
    SHARK(0.08, 0.60, 0.10),
    /// Calls anything, raises nothing.
    CALLING_STATION(-0.10, 0.10, 0.01),
    /// Raises everything, sometimes with nothing.
    MANIAC(-0.05, 0.85, 0.30);

    private final double looseness;
    private final double aggression;
    private final double bluff;

    Personality(double looseness, double aggression, double bluff) {
        this.looseness = looseness;
        this.aggression = aggression;
        this.bluff = bluff;
    }

    /// Added to the equity it needs before it puts chips in; negative
    /// means it continues with less than its pot odds.
    public double looseness() {
        return looseness;
    }

    /// The chance it raises with a hand good enough to continue.
    public double aggression() {
        return aggression;
    }

    /// The chance it bets a hand that should fold.
    public double bluff() {
        return bluff;
    }
}
