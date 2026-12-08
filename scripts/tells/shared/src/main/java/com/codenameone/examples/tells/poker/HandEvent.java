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

/// Something that happened in a hand, in order. The table animates from
/// these and the server sends them to clients, so each says just enough to
/// replay it: the seat, a chip amount and the cards, when there are any.
public final class HandEvent {
    /// The kinds of event.
    public enum Kind {
        /// A blind or ante was posted.
        POST,
        /// Hole cards were dealt to a seat.
        DEAL_HOLE,
        /// Board cards were dealt.
        DEAL_BOARD,
        /// A seat acted; `action` says how.
        ACTION,
        /// A seat showed its cards at showdown.
        SHOW,
        /// A seat won chips from a pot.
        WIN
    }

    private final Kind kind;
    private final int seat;
    private final int amount;
    private final ActionType action;
    private final Card[] cards;

    HandEvent(Kind kind, int seat, int amount, ActionType action, Card[] cards) {
        this.kind = kind;
        this.seat = seat;
        this.amount = amount;
        this.action = action;
        this.cards = cards == null ? new Card[0] : cards.clone();
    }

    /// What happened.
    public Kind kind() {
        return kind;
    }

    /// The seat, or -1 for board cards.
    public int seat() {
        return seat;
    }

    /// Chips posted, put in, or won; for a raise, the street total raised to.
    public int amount() {
        return amount;
    }

    /// The action, for [Kind#ACTION]; otherwise null.
    public ActionType action() {
        return action;
    }

    /// Cards dealt or shown; empty when there are none.
    public Card[] cards() {
        return cards.clone();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(kind);
        if (seat >= 0) {
            sb.append(" seat ").append(seat);
        }
        if (action != null) {
            sb.append(' ').append(action);
        }
        if (amount != 0) {
            sb.append(' ').append(amount);
        }
        for (Card c : cards) {
            sb.append(' ').append(c);
        }
        return sb.toString();
    }
}
