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

/// One pot, the main pot or a side pot: an amount and the seats that can win
/// it. A seat is eligible when it put in at least this pot's level and has
/// not folded.
public final class Pot {
    private final int amount;
    private final int[] eligible;

    /// A pot of this amount for these seats.
    public Pot(int amount, int[] eligible) {
        this.amount = amount;
        this.eligible = eligible.clone();
    }

    /// Chips in the pot.
    public int amount() {
        return amount;
    }

    /// Seats that may win it, ascending.
    public int[] eligible() {
        return eligible.clone();
    }

    /// True if this seat may win it.
    public boolean isEligible(int seat) {
        for (int s : eligible) {
            if (s == seat) {
                return true;
            }
        }
        return false;
    }
}
