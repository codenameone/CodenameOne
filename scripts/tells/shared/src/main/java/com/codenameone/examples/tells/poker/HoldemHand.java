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

/// One hand of no-limit Texas Hold'em, from the blinds to the payout.
///
/// The hand is a state machine driven by [#act]. It enforces turn order,
/// the minimum raise, all-ins, and the rule that an all-in for less than a
/// full raise does not reopen the betting to players who already acted.
/// When no more betting is possible it deals the rest of the board itself,
/// and when the hand ends it builds the side pots and pays them.
///
/// Seats with a starting stack of 0 are empty and are skipped.
public final class HoldemHand {
    private final int n;
    private final int button;
    private final int bigBlind;
    private final Deck deck;

    private final int[] stack;
    private final int[] streetBet;
    private final int[] contributed;
    private final boolean[] inHand;
    private final boolean[] folded;
    private final boolean[] acted;
    /// True for a seat that acted before an incomplete all-in raise: it may
    /// call or fold that raise but not raise again.
    private final boolean[] raiseClosed;
    private final Card[][] hole;
    private final List<Card> board = new ArrayList<Card>();
    private final List<HandEvent> events = new ArrayList<HandEvent>();

    private Street street = Street.PREFLOP;
    private int toAct = -1;
    private int currentBet;
    private int minRaise;
    private int[] won;
    private int[] scores;

    /// Deals a hand. `stacks[i]` is seat i's chips (0 for an empty seat);
    /// at least two seats must have chips.
    public HoldemHand(int[] stacks, int button, int smallBlind, int bigBlind, int ante, Deck deck) {
        this.n = stacks.length;
        this.bigBlind = bigBlind;
        this.deck = deck;
        stack = stacks.clone();
        streetBet = new int[n];
        contributed = new int[n];
        inHand = new boolean[n];
        folded = new boolean[n];
        acted = new boolean[n];
        raiseClosed = new boolean[n];
        hole = new Card[n][];
        int players = 0;
        for (int i = 0; i < n; i++) {
            inHand[i] = stack[i] > 0;
            if (inHand[i]) {
                players++;
            }
        }
        if (players < 2) {
            throw new IllegalArgumentException("need two players");
        }
        this.button = inHand[button] ? button : nextInHand(button);

        if (ante > 0) {
            for (int i = 0; i < n; i++) {
                if (inHand[i]) {
                    // Antes are dead money: they go in the pot, not the bet.
                    int a = Math.min(ante, stack[i]);
                    stack[i] -= a;
                    contributed[i] += a;
                    events.add(new HandEvent(HandEvent.Kind.POST, i, a, null, null));
                }
            }
        }
        int sb;
        int bb;
        if (players == 2) {
            // Heads up the button posts the small blind and acts first.
            sb = this.button;
            bb = nextInHand(sb);
        } else {
            sb = nextInHand(this.button);
            bb = nextInHand(sb);
        }
        post(sb, smallBlind);
        post(bb, bigBlind);
        currentBet = Math.max(streetBet[sb], streetBet[bb]);
        minRaise = bigBlind;

        for (int round = 0; round < 2; round++) {
            int seat = nextInHand(this.button);
            for (int k = 0; k < players; k++) {
                if (hole[seat] == null) {
                    hole[seat] = new Card[2];
                }
                hole[seat][round] = deck.deal();
                seat = nextInHand(seat);
            }
        }
        for (int i = 0; i < n; i++) {
            if (inHand[i]) {
                events.add(new HandEvent(HandEvent.Kind.DEAL_HOLE, i, 0, null, hole[i]));
            }
        }
        toAct = nextToActFrom(bb);
        advanceIfRoundOver();
    }

    private void post(int seat, int amount) {
        int a = Math.min(amount, stack[seat]);
        stack[seat] -= a;
        streetBet[seat] += a;
        contributed[seat] += a;
        events.add(new HandEvent(HandEvent.Kind.POST, seat, a, null, null));
    }

    // ---- queries -------------------------------------------------------

    /// Number of seats.
    public int seats() {
        return n;
    }

    /// The dealer button.
    public int button() {
        return button;
    }

    /// The current street, or [Street#COMPLETE].
    public Street street() {
        return street;
    }

    /// True once the pots are paid.
    public boolean isComplete() {
        return street == Street.COMPLETE;
    }

    /// The seat whose turn it is, or -1 when nobody can act.
    public int toAct() {
        return toAct;
    }

    /// Chips behind for a seat.
    public int stack(int seat) {
        return stack[seat];
    }

    /// What a seat has put in on this street.
    public int streetBet(int seat) {
        return streetBet[seat];
    }

    /// The bet to match on this street.
    public int currentBet() {
        return currentBet;
    }

    /// Everything in the middle, all streets.
    public int potTotal() {
        int t = 0;
        for (int c : contributed) {
            t += c;
        }
        return t;
    }

    /// A seat's hole cards, or null for an empty seat.
    public Card[] hole(int seat) {
        return hole[seat] == null ? null : hole[seat].clone();
    }

    /// The board so far.
    public Card[] board() {
        return board.toArray(new Card[board.size()]);
    }

    /// True if the seat was dealt in and has not folded.
    public boolean isLive(int seat) {
        return inHand[seat] && !folded[seat];
    }

    /// True if the seat has folded.
    public boolean hasFolded(int seat) {
        return folded[seat];
    }

    /// True if the seat is in with no chips behind.
    public boolean isAllIn(int seat) {
        return inHand[seat] && !folded[seat] && stack[seat] == 0;
    }

    /// Chips the seat to act must add to call; 0 means it can check.
    public int toCall() {
        if (toAct < 0) {
            return 0;
        }
        return Math.min(currentBet - streetBet[toAct], stack[toAct]);
    }

    /// The smallest legal raise-to for the seat to act, or 0 if it cannot
    /// raise. An all-in for less than this is still allowed; see
    /// [#maxRaiseTo].
    public int minRaiseTo() {
        if (!canRaise()) {
            return 0;
        }
        int target = currentBet + minRaise;
        return Math.min(target, streetBet[toAct] + stack[toAct]);
    }

    /// The largest raise-to for the seat to act: all its chips.
    public int maxRaiseTo() {
        if (!canRaise()) {
            return 0;
        }
        return streetBet[toAct] + stack[toAct];
    }

    /// True if the seat to act may raise.
    public boolean canRaise() {
        if (toAct < 0 || raiseClosed[toAct]) {
            return false;
        }
        if (streetBet[toAct] + stack[toAct] <= currentBet) {
            return false;
        }
        // Raising is pointless when every other live seat is all-in.
        for (int i = 0; i < n; i++) {
            if (i != toAct && isLive(i) && stack[i] > 0) {
                return true;
            }
        }
        return false;
    }

    /// Everything that has happened so far.
    public List<HandEvent> events() {
        return new ArrayList<HandEvent>(events);
    }

    /// What each seat won, once complete; null before.
    public int[] winnings() {
        return won == null ? null : won.clone();
    }

    /// Showdown scores from [HandEvaluator], once complete; 0 for seats
    /// that folded or when nobody had to show. Null before.
    public int[] scores() {
        return scores == null ? null : scores.clone();
    }

    // ---- acting --------------------------------------------------------

    /// Applies the action of the seat to act. `raiseTo` is the street total
    /// for [ActionType#RAISE] and is ignored otherwise.
    ///
    /// @throws IllegalStateException if it is not that seat's turn
    /// @throws IllegalArgumentException if the action is not legal now
    public void act(int seat, ActionType type, int raiseTo) {
        if (seat != toAct) {
            throw new IllegalStateException("seat " + seat + " acted out of turn; " + toAct + " is to act");
        }
        int owed = currentBet - streetBet[seat];
        switch (type) {
            case FOLD:
                folded[seat] = true;
                events.add(new HandEvent(HandEvent.Kind.ACTION, seat, 0, type, null));
                break;
            case CHECK:
                if (owed > 0) {
                    throw new IllegalArgumentException("cannot check facing " + owed);
                }
                events.add(new HandEvent(HandEvent.Kind.ACTION, seat, 0, type, null));
                break;
            case CALL: {
                if (owed <= 0) {
                    throw new IllegalArgumentException("nothing to call");
                }
                int pay = Math.min(owed, stack[seat]);
                put(seat, pay);
                events.add(new HandEvent(HandEvent.Kind.ACTION, seat, pay, type, null));
                break;
            }
            case RAISE:
                raise(seat, raiseTo);
                break;
            default:
                throw new IllegalArgumentException(String.valueOf(type));
        }
        acted[seat] = true;
        toAct = nextToActFrom(seat);
        advanceIfRoundOver();
    }

    private void raise(int seat, int raiseTo) {
        if (!canRaise()) {
            throw new IllegalArgumentException("seat " + seat + " cannot raise");
        }
        int allIn = streetBet[seat] + stack[seat];
        if (raiseTo > allIn) {
            throw new IllegalArgumentException("raise to " + raiseTo + " exceeds stack " + allIn);
        }
        int increment = raiseTo - currentBet;
        boolean full = increment >= minRaise;
        if (!full && raiseTo != allIn) {
            throw new IllegalArgumentException("raise to " + raiseTo + " is below the minimum " + (currentBet + minRaise));
        }
        put(seat, raiseTo - streetBet[seat]);
        events.add(new HandEvent(HandEvent.Kind.ACTION, seat, raiseTo, ActionType.RAISE, null));
        if (full) {
            minRaise = increment;
            for (int i = 0; i < n; i++) {
                if (i != seat) {
                    acted[i] = false;
                    raiseClosed[i] = false;
                }
            }
        } else {
            // Short all-in: everyone must answer it, but those who already
            // acted may not raise again on its account.
            for (int i = 0; i < n; i++) {
                if (i != seat && acted[i]) {
                    raiseClosed[i] = true;
                    acted[i] = false;
                }
            }
        }
        currentBet = raiseTo;
    }

    private void put(int seat, int chips) {
        stack[seat] -= chips;
        streetBet[seat] += chips;
        contributed[seat] += chips;
    }

    // ---- flow ----------------------------------------------------------

    private int nextInHand(int from) {
        for (int k = 1; k <= n; k++) {
            int s = (from + k) % n;
            if (inHand[s]) {
                return s;
            }
        }
        return -1;
    }

    /// The next seat after `from` that still owes an action, or -1.
    private int nextToActFrom(int from) {
        for (int k = 1; k <= n; k++) {
            int s = (from + k) % n;
            if (isLive(s) && stack[s] > 0 && (!acted[s] || streetBet[s] < currentBet)) {
                // Alone with chips and owing nothing, there is nobody to bet
                // against: no decision to make.
                if (streetBet[s] >= currentBet && !othersCanBet(s)) {
                    return -1;
                }
                return s;
            }
        }
        return -1;
    }

    private boolean othersCanBet(int seat) {
        for (int i = 0; i < n; i++) {
            if (i != seat && isLive(i) && stack[i] > 0) {
                return true;
            }
        }
        return false;
    }

    private int liveCount() {
        int c = 0;
        for (int i = 0; i < n; i++) {
            if (isLive(i)) {
                c++;
            }
        }
        return c;
    }

    private void advanceIfRoundOver() {
        while (street != Street.COMPLETE) {
            if (liveCount() == 1) {
                finish(false);
                return;
            }
            if (toAct >= 0) {
                return;
            }
            if (street == Street.RIVER) {
                finish(true);
                return;
            }
            nextStreet();
        }
    }

    private void nextStreet() {
        int count = street == Street.PREFLOP ? 3 : 1;
        street = Street.values()[street.ordinal() + 1];
        Card[] dealt = new Card[count];
        for (int i = 0; i < count; i++) {
            dealt[i] = deck.deal();
            board.add(dealt[i]);
        }
        events.add(new HandEvent(HandEvent.Kind.DEAL_BOARD, -1, 0, null, dealt));
        for (int i = 0; i < n; i++) {
            streetBet[i] = 0;
            acted[i] = false;
            raiseClosed[i] = false;
        }
        currentBet = 0;
        minRaise = bigBlind;
        toAct = nextToActFrom(button);
        // With one or no seats able to bet, nobody acts: the loop in
        // advanceIfRoundOver runs the board out.
        int canBet = 0;
        for (int i = 0; i < n; i++) {
            if (isLive(i) && stack[i] > 0) {
                canBet++;
            }
        }
        if (canBet < 2) {
            toAct = -1;
        }
    }

    private void finish(boolean showdown) {
        int[] s = new int[n];
        if (showdown) {
            Card[] b = board();
            for (int i = 0; i < n; i++) {
                if (isLive(i)) {
                    s[i] = HandEvaluator.evaluate(hole[i], b);
                    events.add(new HandEvent(HandEvent.Kind.SHOW, i, 0, null, hole[i]));
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                if (isLive(i)) {
                    s[i] = 1;
                }
            }
        }
        List<Pot> pots = PotManager.buildPots(contributed, notLive());
        won = PotManager.award(pots, s, button);
        for (int i = 0; i < n; i++) {
            if (won[i] > 0) {
                stack[i] += won[i];
                events.add(new HandEvent(HandEvent.Kind.WIN, i, won[i], null, null));
            }
        }
        scores = showdown ? s : new int[n];
        toAct = -1;
        street = Street.COMPLETE;
    }

    private boolean[] notLive() {
        boolean[] f = new boolean[n];
        for (int i = 0; i < n; i++) {
            f[i] = !isLive(i);
        }
        return f;
    }
}
