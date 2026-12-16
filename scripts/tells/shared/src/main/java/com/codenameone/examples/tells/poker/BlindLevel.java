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

/// One step of a blind schedule.
public final class BlindLevel {
    private final int smallBlind;
    private final int bigBlind;
    private final int ante;

    /// A level with these blinds and per-seat ante.
    public BlindLevel(int smallBlind, int bigBlind, int ante) {
        this.smallBlind = smallBlind;
        this.bigBlind = bigBlind;
        this.ante = ante;
    }

    /// The small blind.
    public int smallBlind() {
        return smallBlind;
    }

    /// The big blind.
    public int bigBlind() {
        return bigBlind;
    }

    /// The ante each seat posts, 0 for none.
    public int ante() {
        return ante;
    }
}
