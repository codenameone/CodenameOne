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

/// The nine kinds of poker hand, weakest first.
public enum HandCategory {
    /// No pair.
    HIGH_CARD("High card"),
    /// One pair.
    PAIR("Pair"),
    /// Two pair.
    TWO_PAIR("Two pair"),
    /// Three of a kind.
    TRIPS("Three of a kind"),
    /// Five ranks in a row.
    STRAIGHT("Straight"),
    /// Five of one suit.
    FLUSH("Flush"),
    /// Trips and a pair.
    FULL_HOUSE("Full house"),
    /// Four of a kind.
    QUADS("Four of a kind"),
    /// A straight in one suit.
    STRAIGHT_FLUSH("Straight flush");

    private final String label;

    HandCategory(String label) {
        this.label = label;
    }

    /// The name shown at the table.
    public String label() {
        return label;
    }
}
