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

/// Estimates how often a hand wins by dealing out the unknown cards at
/// random. The bots decide with this; the trainer uses it to know when the
/// player was holding something worth hiding.
public final class Equity {
    private Equity() {
    }

    /// The share of the pot `hole` wins on average against `opponents`
    /// random hands, given the board so far, from `trials` deals. Ties
    /// count as the fraction of the pot won.
    public static double estimate(Card[] hole, Card[] board, int opponents, int trials, SeededRandom random) {
        boolean[] used = new boolean[52];
        for (Card c : hole) {
            used[c.id()] = true;
        }
        for (Card c : board) {
            used[c.id()] = true;
        }
        int[] pool = new int[52];
        int poolSize = 0;
        for (int i = 0; i < 52; i++) {
            if (!used[i]) {
                pool[poolSize++] = i;
            }
        }
        int need = (5 - board.length) + opponents * 2;
        Card[] fullBoard = new Card[5];
        System.arraycopy(board, 0, fullBoard, 0, board.length);
        Card[] opp = new Card[2];
        double total = 0;
        for (int t = 0; t < trials; t++) {
            // Partial Fisher-Yates: the first `need` slots are the draw.
            for (int i = 0; i < need; i++) {
                int j = i + random.nextInt(poolSize - i);
                int tmp = pool[i];
                pool[i] = pool[j];
                pool[j] = tmp;
            }
            int k = 0;
            for (int b = board.length; b < 5; b++) {
                fullBoard[b] = Card.of(pool[k++]);
            }
            int mine = HandEvaluator.evaluate(hole, fullBoard);
            int ties = 0;
            boolean lost = false;
            for (int o = 0; o < opponents && !lost; o++) {
                opp[0] = Card.of(pool[k++]);
                opp[1] = Card.of(pool[k++]);
                int theirs = HandEvaluator.evaluate(opp, fullBoard);
                if (theirs > mine) {
                    lost = true;
                } else if (theirs == mine) {
                    ties++;
                }
            }
            if (!lost) {
                total += 1.0 / (ties + 1);
            }
        }
        return total / trials;
    }
}
