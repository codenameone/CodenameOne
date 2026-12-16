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
package com.codenameone.examples.tells.api;

/// What a submitted session can honestly claim, and nothing else.
///
/// Solo, trainer and daily sessions are played in the app against bots, and
/// the server does not deal them again: keeping a second copy of every bot
/// decision in step costs more than the leaderboards of a sample are worth.
/// Instead a session is held to arithmetic poker cannot exceed. Every seat
/// starts with [#STARTING_STACK] and chips are never created, so nobody ends
/// with more than the whole table; and a hand takes time to deal. A session
/// past that is refused; one that is merely remarkable is kept but flagged
/// for the console.
///
/// Royale games are different: the server deals them (`TableEndpoint`) and
/// records the result itself, so a client never submits one.
public final class ScoreBounds {
    /// Chips each seat starts a session with.
    public static final int STARTING_STACK = 1000;
    /// Seats at a solo table: the player and five bots.
    public static final int SEATS = 6;
    /// The most chips a session can end with: everything on the table.
    public static final int MAX_CHIPS = STARTING_STACK * SEATS;
    /// The fastest a hand can be dealt, animated and acted on, in seconds.
    public static final int MIN_SECONDS_PER_HAND = 3;
    /// The longest a session can last, in seconds: an hour.
    public static final int MAX_SECONDS = 3600;
    /// The poker face score's ceiling.
    public static final int MAX_FACE_SCORE = 100;
    /// Taking most of the table faster than this is flagged for a person.
    public static final int SUSPICIOUS_SECONDS = 120;
    /// "Most of the table": three quarters of every chip in play.
    public static final int SUSPICIOUS_CHIPS = MAX_CHIPS * 3 / 4;

    private ScoreBounds() {
    }

    /// True when ending with `chips` after `hands` hands, `wins` of them won,
    /// in `seconds`, could have happened.
    public static boolean possible(long chips, int hands, int wins, int seconds) {
        if (chips < 0 || chips > MAX_CHIPS || hands < 0 || wins < 0 || wins > hands
                || seconds <= 0 || seconds > MAX_SECONDS) {
            return false;
        }
        if (hands > seconds / MIN_SECONDS_PER_HAND + 2) {
            return false;
        }
        // Chips above the starting stack were won in some hand.
        return chips <= STARTING_STACK || wins > 0;
    }

    /// True when a possible session is still worth a second look.
    public static boolean suspicious(long chips, int seconds) {
        return chips >= SUSPICIOUS_CHIPS && seconds < SUSPICIOUS_SECONDS;
    }
}
