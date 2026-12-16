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

/// Ranks poker hands. [#evaluate] returns a score where a higher number is a
/// better hand and equal numbers split the pot. The category sits in bits 20
/// and up and up to five tie-break ranks fill four bits each below it.
public final class HandEvaluator {
    private HandEvaluator() {
    }

    /// The best five-card score among 5 to 7 cards.
    public static int evaluate(Card... cards) {
        int n = cards.length;
        if (n < 5 || n > 7) {
            throw new IllegalArgumentException(n + " cards");
        }
        int best = -1;
        Card[] five = new Card[5];
        // Choose which cards to leave out: none, one or two.
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                for (int c = b + 1; c < n; c++) {
                    for (int d = c + 1; d < n; d++) {
                        for (int e = d + 1; e < n; e++) {
                            five[0] = cards[a];
                            five[1] = cards[b];
                            five[2] = cards[c];
                            five[3] = cards[d];
                            five[4] = cards[e];
                            int s = evaluate5(five);
                            if (s > best) {
                                best = s;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    /// The best score of two hole cards with the board.
    public static int evaluate(Card[] hole, Card[] board) {
        Card[] all = new Card[hole.length + board.length];
        System.arraycopy(hole, 0, all, 0, hole.length);
        System.arraycopy(board, 0, all, hole.length, board.length);
        return evaluate(all);
    }

    /// The category a score belongs to.
    public static HandCategory category(int score) {
        return HandCategory.values()[score >>> 20];
    }

    private static int evaluate5(Card[] c) {
        int[] counts = new int[15];
        int suitMask = 0;
        int rankMask = 0;
        for (Card card : c) {
            counts[card.rank()]++;
            suitMask |= 1 << card.suit();
            rankMask |= 1 << card.rank();
        }
        boolean flush = Integer.bitCount(suitMask) == 1;
        int straightHigh = straightHigh(rankMask);

        // Ranks ordered by count, then by rank, descending.
        int[] order = new int[5];
        int k = 0;
        for (int cnt = 4; cnt >= 1; cnt--) {
            for (int r = 14; r >= 2; r--) {
                if (counts[r] == cnt) {
                    order[k++] = r;
                }
            }
        }
        int maxCount = counts[order[0]];
        int distinct = k;

        HandCategory cat;
        if (straightHigh > 0 && flush) {
            return score(HandCategory.STRAIGHT_FLUSH, straightHigh);
        } else if (maxCount == 4) {
            cat = HandCategory.QUADS;
        } else if (maxCount == 3 && distinct == 2) {
            cat = HandCategory.FULL_HOUSE;
        } else if (flush) {
            cat = HandCategory.FLUSH;
        } else if (straightHigh > 0) {
            return score(HandCategory.STRAIGHT, straightHigh);
        } else if (maxCount == 3) {
            cat = HandCategory.TRIPS;
        } else if (maxCount == 2 && distinct == 3) {
            cat = HandCategory.TWO_PAIR;
        } else if (maxCount == 2) {
            cat = HandCategory.PAIR;
        } else {
            cat = HandCategory.HIGH_CARD;
        }
        int s = cat.ordinal();
        for (int i = 0; i < 5; i++) {
            s = (s << 4) | (i < distinct ? order[i] : 0);
        }
        return s;
    }

    private static int score(HandCategory cat, int high) {
        return (cat.ordinal() << 20) | (high << 16);
    }

    /// The high card of a five-rank straight in the mask, or 0. The wheel
    /// (A-2-3-4-5) counts as five-high.
    private static int straightHigh(int mask) {
        for (int high = 14; high >= 6; high--) {
            int need = 0x1F << (high - 4);
            if ((mask & need) == need) {
                return high;
            }
        }
        int wheel = (1 << 14) | (1 << 2) | (1 << 3) | (1 << 4) | (1 << 5);
        return (mask & wheel) == wheel ? 5 : 0;
    }
}
