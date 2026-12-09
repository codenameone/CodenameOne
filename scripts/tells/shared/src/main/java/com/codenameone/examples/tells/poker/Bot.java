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

/// A computer opponent. It estimates its equity by simulation, compares it
/// with the pot odds, shifts both by its [Personality], and, when it has a
/// [TellRead] on the player it is facing, by what their face gave away. A
/// player who leaks strength gets fewer calls; one who leaks weakness gets
/// bluffed and raised. That is the trainer's lesson in chips.
public final class Bot {
    private static final int TRIALS = 400;

    private final Personality personality;
    private final SeededRandom random;

    /// A bot with this style, deciding from this generator.
    public Bot(Personality personality, SeededRandom random) {
        this.personality = personality;
        this.random = random;
    }

    /// The bot's style.
    public Personality personality() {
        return personality;
    }

    /// Decides for the seat to act in `hand`, which must be this bot's.
    /// `read` is what it sees on the most dangerous live opponent.
    public BotDecision decide(HoldemHand hand, TellRead read) {
        int seat = hand.toAct();
        if (seat < 0) {
            throw new IllegalStateException("nobody to act");
        }
        int opponents = 0;
        for (int i = 0; i < hand.seats(); i++) {
            if (i != seat && hand.isLive(i)) {
                opponents++;
            }
        }
        double equity = Equity.estimate(hand.hole(seat), hand.board(), opponents, TRIALS, random);
        // A read pulls the bot's view of its own chances: strength across
        // the table makes its hand worth less, weakness worth more.
        double shift = (0.5 - read.strength()) * read.confidence() * 0.5;
        equity = Math.max(0, Math.min(1, equity + shift));

        int toCall = hand.toCall();
        int pot = hand.potTotal();
        double potOdds = toCall == 0 ? 0 : (double) toCall / (pot + toCall);
        double need = potOdds + personality.looseness();

        boolean strong = equity > need + 0.15 || (toCall == 0 && equity > 1.0 / (opponents + 1) + 0.1);
        boolean raise = hand.canRaise()
                && ((strong && random.nextDouble() < personality.aggression())
                || random.nextDouble() < personality.bluff() + bluffBonus(read));
        if (raise) {
            return new BotDecision(ActionType.RAISE, sizeRaise(hand, equity));
        }
        if (toCall == 0) {
            return new BotDecision(ActionType.CHECK, 0);
        }
        if (equity >= need) {
            return new BotDecision(ActionType.CALL, 0);
        }
        return new BotDecision(ActionType.FOLD, 0);
    }

    /// Extra bluffs against an opponent who looks weak.
    private static double bluffBonus(TellRead read) {
        double weakness = Math.max(0, 0.5 - read.strength()) * 2;
        return weakness * read.confidence() * 0.3;
    }

    private int sizeRaise(HoldemHand hand, double equity) {
        int min = hand.minRaiseTo();
        int max = hand.maxRaiseTo();
        int pot = hand.potTotal();
        // Half pot to pot, more with a better hand, plus the call.
        double fraction = 0.5 + 0.5 * equity + 0.25 * random.nextDouble();
        int target = hand.currentBet() + (int) (pot * fraction);
        if (equity > 0.85 && personality == Personality.MANIAC) {
            target = max;
        }
        return Math.max(min, Math.min(max, target));
    }
}
