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

/// A playing card, stored as one int from 0 to 51: `rank * 4 + suit`, where
/// rank 0 is a deuce and rank 12 an ace. Cards are interned, so `==` works.
public final class Card {
    /// Rank letters, deuce first.
    private static final String RANKS = "23456789TJQKA";
    /// Suit letters: clubs, diamonds, hearts, spades.
    private static final String SUITS = "cdhs";
    private static final Card[] ALL = new Card[52];

    static {
        for (int i = 0; i < 52; i++) {
            ALL[i] = new Card(i);
        }
    }

    private final int id;

    private Card(int id) {
        this.id = id;
    }

    /// The card with this id, 0 to 51.
    public static Card of(int id) {
        if (id < 0 || id > 51) {
            throw new IllegalArgumentException("card id " + id);
        }
        return ALL[id];
    }

    /// The card with this rank (2 to 14) and suit (0 to 3).
    public static Card of(int rank, int suit) {
        return of((rank - 2) * 4 + suit);
    }

    /// Parses two characters such as "As" or "Td".
    public static Card parse(String s) {
        if (s == null || s.length() != 2) {
            throw new IllegalArgumentException("card " + s);
        }
        int r = RANKS.indexOf(Character.toUpperCase(s.charAt(0)));
        int su = SUITS.indexOf(Character.toLowerCase(s.charAt(1)));
        if (r < 0 || su < 0) {
            throw new IllegalArgumentException("card " + s);
        }
        return ALL[r * 4 + su];
    }

    /// Parses cards separated by spaces, such as "As Kd 7c".
    public static Card[] parseAll(String s) {
        String t = s.trim();
        if (t.length() == 0) {
            return new Card[0];
        }
        // By hand: String.split is not on every device.
        java.util.List<Card> out = new java.util.ArrayList<Card>();
        int i = 0;
        while (i < t.length()) {
            int end = t.indexOf(' ', i);
            if (end < 0) {
                end = t.length();
            }
            if (end > i) {
                out.add(parse(t.substring(i, end)));
            }
            i = end + 1;
        }
        return out.toArray(new Card[out.size()]);
    }

    /// 0 to 51.
    public int id() {
        return id;
    }

    /// 2 (deuce) to 14 (ace).
    public int rank() {
        return id / 4 + 2;
    }

    /// 0 clubs, 1 diamonds, 2 hearts, 3 spades.
    public int suit() {
        return id % 4;
    }

    /// True for hearts and diamonds.
    public boolean isRed() {
        int s = suit();
        return s == 1 || s == 2;
    }

    @Override
    public String toString() {
        return "" + RANKS.charAt(id / 4) + SUITS.charAt(id % 4);
    }
}
