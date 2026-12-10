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

import java.util.ArrayList;
import java.util.List;

/// Splits what each seat put in during a hand into a main pot and side pots,
/// and pays them out.
public final class PotManager {
    private PotManager() {
    }

    /// The pots for these contributions. `folded[i]` seats contributed but
    /// can win nothing; their chips still count toward every level they
    /// reached. A level nobody unfolded reached is merged into the pot below,
    /// so a folded seat's overbet is not lost.
    public static List<Pot> buildPots(int[] contributed, boolean[] folded) {
        int n = contributed.length;
        List<Pot> pots = new ArrayList<Pot>();
        int[] levels = distinctLevels(contributed, folded);
        int previous = 0;
        for (int level : levels) {
            int amount = 0;
            for (int i = 0; i < n; i++) {
                int part = Math.min(contributed[i], level) - Math.min(contributed[i], previous);
                if (part > 0) {
                    amount += part;
                }
            }
            int[] eligible = eligibleAt(contributed, folded, level);
            if (amount > 0) {
                if (eligible.length == 0 && !pots.isEmpty()) {
                    Pot last = pots.remove(pots.size() - 1);
                    pots.add(new Pot(last.amount() + amount, last.eligible()));
                } else {
                    pots.add(new Pot(amount, eligible));
                }
            }
            previous = level;
        }
        // Chips above the highest unfolded level (a folded seat's overbet).
        int extra = 0;
        for (int i = 0; i < n; i++) {
            if (contributed[i] > previous) {
                extra += contributed[i] - previous;
            }
        }
        if (extra > 0) {
            if (pots.isEmpty()) {
                pots.add(new Pot(extra, new int[0]));
            } else {
                Pot last = pots.remove(pots.size() - 1);
                pots.add(new Pot(last.amount() + extra, last.eligible()));
            }
        }
        return pots;
    }

    /// Pays each pot to the best score among its eligible seats. A split
    /// pot's odd chips go one at a time to the tied winners closest to the
    /// left of the button. `scores[i]` is ignored for ineligible seats.
    /// Returns what each seat won.
    public static int[] award(List<Pot> pots, int[] scores, int button) {
        int n = scores.length;
        int[] won = new int[n];
        for (Pot pot : pots) {
            int[] eligible = pot.eligible();
            if (eligible.length == 0) {
                continue;
            }
            int best = Integer.MIN_VALUE;
            for (int s : eligible) {
                best = Math.max(best, scores[s]);
            }
            List<Integer> winners = new ArrayList<Integer>();
            for (int step = 1; step <= n; step++) {
                int seat = (button + step) % n;
                if (pot.isEligible(seat) && scores[seat] == best) {
                    winners.add(seat);
                }
            }
            int share = pot.amount() / winners.size();
            int odd = pot.amount() % winners.size();
            for (int i = 0; i < winners.size(); i++) {
                won[winners.get(i)] += share + (i < odd ? 1 : 0);
            }
        }
        return won;
    }

    private static int[] distinctLevels(int[] contributed, boolean[] folded) {
        int[] tmp = new int[contributed.length];
        int k = 0;
        for (int i = 0; i < contributed.length; i++) {
            if (!folded[i] && contributed[i] > 0) {
                boolean seen = false;
                for (int j = 0; j < k; j++) {
                    if (tmp[j] == contributed[i]) {
                        seen = true;
                        break;
                    }
                }
                if (!seen) {
                    tmp[k++] = contributed[i];
                }
            }
        }
        int[] out = new int[k];
        System.arraycopy(tmp, 0, out, 0, k);
        java.util.Arrays.sort(out);
        return out;
    }

    private static int[] eligibleAt(int[] contributed, boolean[] folded, int level) {
        int k = 0;
        int[] tmp = new int[contributed.length];
        for (int i = 0; i < contributed.length; i++) {
            if (!folded[i] && contributed[i] >= level) {
                tmp[k++] = i;
            }
        }
        int[] out = new int[k];
        System.arraycopy(tmp, 0, out, 0, k);
        return out;
    }
}
