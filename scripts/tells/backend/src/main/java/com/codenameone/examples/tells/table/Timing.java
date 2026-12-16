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
package com.codenameone.examples.tells.table;

import com.codenameone.examples.tells.poker.SeededRandom;

/// How fast a game runs. The defaults are for people; tests make everything
/// immediate and drive the clock themselves.
public final class Timing {
    /// How long a person has to act.
    public long turnMillis = 20000;
    /// A bot thinks between these two, so it does not answer instantly.
    public long botMinMillis = 700;
    public long botMaxMillis = 2200;
    /// The pause after a hand, to see the showdown.
    public long nextHandMillis = 3000;
    /// The pause before the first deal, to find your seat.
    public long firstHandMillis = 2000;
    /// How long the royale lobby waits for people before filling with bots.
    public long lobbyMillis = 15000;
    /// Players in a royale: people first, then bots.
    public int field = 12;

    /// Everything immediate, for tests.
    public static Timing instant() {
        Timing t = new Timing();
        t.turnMillis = 20000;
        t.botMinMillis = 0;
        t.botMaxMillis = 0;
        t.nextHandMillis = 0;
        t.firstHandMillis = 0;
        t.lobbyMillis = 0;
        return t;
    }

    long botMillis(SeededRandom random) {
        long span = botMaxMillis - botMinMillis;
        return botMinMillis + (span <= 0 ? 0 : random.nextInt((int) span));
    }
}
