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

/// A shuffled deck dealt from the top. The shuffle is Fisher-Yates over a
/// [SeededRandom], so the server can store the seed instead of the order.
public final class Deck {
    private final int[] order = new int[52];
    private int next;

    /// A deck shuffled by this seed.
    public Deck(long seed) {
        this(new SeededRandom(seed));
    }

    /// A deck shuffled by this generator.
    public Deck(SeededRandom random) {
        for (int i = 0; i < 52; i++) {
            order[i] = i;
        }
        for (int i = 51; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int t = order[i];
            order[i] = order[j];
            order[j] = t;
        }
    }

    /// A deck with these cards on top, in order, then the rest unshuffled.
    /// For tests and scripted tutorial hands.
    public static Deck stacked(Card... top) {
        Deck d = new Deck(1);
        boolean[] used = new boolean[52];
        int i = 0;
        for (Card c : top) {
            if (used[c.id()]) {
                throw new IllegalArgumentException("duplicate " + c);
            }
            used[c.id()] = true;
            d.order[i++] = c.id();
        }
        for (int id = 0; id < 52; id++) {
            if (!used[id]) {
                d.order[i++] = id;
            }
        }
        return d;
    }

    /// Deals the top card.
    public Card deal() {
        if (next >= 52) {
            throw new IllegalStateException("deck is empty");
        }
        return Card.of(order[next++]);
    }

    /// Cards left.
    public int remaining() {
        return 52 - next;
    }
}
