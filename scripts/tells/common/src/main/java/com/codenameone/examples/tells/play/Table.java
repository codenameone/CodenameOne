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
package com.codenameone.examples.tells.play;

import com.codenameone.examples.tells.api.ScoreBounds;
import com.codenameone.examples.tells.poker.ActionType;
import com.codenameone.examples.tells.poker.BlindLevel;
import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.Deck;
import com.codenameone.examples.tells.poker.HandEvent;
import com.codenameone.examples.tells.poker.HoldemHand;
import com.codenameone.examples.tells.poker.RoyaleRules;
import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.poker.TellRead;
import java.util.List;

/// A session at a table on this phone: you in seat 0 and five characters
/// from the [Cast], playing hand after hand until you bust, take every chip,
/// cash out, or -- for the daily table -- the hands run out.
///
/// It is the game without the pictures. Time moves only when [#advance(float)]
/// is called, so the view drives it once a frame and a test drives it as fast
/// as it likes; both see exactly the same game for a seed. Every pause --
/// a bot thinking, the cards being dealt, the showdown -- is game time.
public final class Table {
    public static final int SOLO = 0;
    public static final int TRAINER = 1;
    public static final int DAILY = 2;
    public static final int SEATS = 6;
    public static final int YOU = 0;
    /// The daily table is this many hands, the same deals for everybody.
    public static final int DAILY_HANDS = 30;
    /// Blinds go up every this many hands.
    public static final int HANDS_PER_LEVEL = 8;
    /// The opening big blind.
    public static final int START_BB = 20;
    /// A session ends before the server stops believing it.
    public static final float CLOSING_TIME = ScoreBounds.MAX_SECONDS - 120;

    /// What the view and the screen around it hear. Called from whichever
    /// thread calls [#advance(float)] or [#act(ActionType, int)].
    public interface Listener {
        /// A new hand: the cards are about to be dealt.
        void handStarted(HoldemHand hand);

        /// Something happened in the hand, in order.
        void event(HoldemHand hand, HandEvent event);

        /// A character says something; seat [#YOU] is never the speaker.
        void says(int seat, String line);

        /// The hand is settled and the chips have moved.
        void handOver(HoldemHand hand);

        /// The session is over; [#score()] is final.
        void sessionOver(Table table);
    }

    /// Something that reads the player's face. The trainer installs one; the
    /// bots then lean on what it says.
    public interface TellSource {
        TellRead read(HoldemHand hand);
    }

    public final int mode;
    public final long seed;
    public final Cast.Character[] cast;
    private final SeededRandom random;
    private final Bot[] bots = new Bot[SEATS];
    private final int[] stacks = new int[SEATS];
    private final boolean[] spoke = new boolean[SEATS];
    private Listener listener;
    private TellSource tells;
    private HoldemHand hand;
    private int seen;
    private int button = -1;
    private float pause;
    private int shoves;
    /// Hands dealt, hands you won a pot in, and seconds at the table.
    public int hands;
    public int wins;
    public float time;
    public boolean over;
    /// Whether the current hand's chips have been moved into the stacks.
    /// A hand completes on one tick and settles on a later one, after the
    /// view's pause: cashing out in between must settle it first, or the
    /// result reads the stacks from before the hand.
    private boolean settled;
    /// The poker face score for the session, 0 to 100; set by the trainer.
    public int faceScore;
    /// The biggest pot you took, for the result card.
    public int biggestPot;
    private int rebuys;
    private int debt;
    private Bot autopilot;

    public Table(int mode, long seed) {
        this.mode = mode;
        this.seed = seed;
        this.random = new SeededRandom(seed);
        this.cast = Cast.table(SEATS, random);
        for (int i = 0; i < SEATS; i++) {
            stacks[i] = ScoreBounds.STARTING_STACK;
            if (i != YOU) {
                bots[i] = new Bot(cast[i].style, new SeededRandom(random.nextLong()));
            }
        }
        pause = 0.8f;
    }

    /// Rebuy tokens from the shop: busting with one left puts a fresh stack
    /// in front of you. The house lends it, so it comes off the final score
    /// and a session never ends with more chips than the table started with.
    public void addRebuys(int n) {
        rebuys += Math.max(0, n);
    }

    public int rebuysLeft() {
        return rebuys;
    }

    /// Lets a bot play your seat: the lobby's table plays itself.
    public void setAutopilot(Bot autopilot) {
        this.autopilot = autopilot;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setTellSource(TellSource tells) {
        this.tells = tells;
    }

    /// The hand in progress, or the last one; null before the first deal.
    public HoldemHand hand() {
        return hand;
    }

    /// A seat's chips: in the hand when one is going, else between hands.
    public int stack(int seat) {
        return hand != null && !hand.isComplete() ? hand.stack(seat) : stacks[seat];
    }

    /// True while the table waits for you.
    public boolean yourTurn() {
        return !over && hand != null && !hand.isComplete() && hand.toAct() == YOU && pause <= 0;
    }

    /// The current blinds.
    public BlindLevel level() {
        return RoyaleRules.level(hands / HANDS_PER_LEVEL, START_BB);
    }

    /// What you finish with: your stack, less anything you have put into a
    /// hand still being played.
    public int score() {
        int chips = hand != null && !hand.isComplete() ? hand.stack(YOU) : stacks[YOU];
        return Math.max(0, chips - debt);
    }

    /// Seconds rounded up, as the server is told.
    public int seconds() {
        return Math.max(1, (int) Math.ceil(time));
    }

    // ---- the clock ------------------------------------------------------

    /// Moves the table on by `dt` seconds.
    public void advance(float dt) {
        if (over) {
            return;
        }
        time += dt;
        pause -= dt;
        if (time >= CLOSING_TIME) {
            end();
            return;
        }
        if (pause > 0) {
            return;
        }
        if (hand == null || hand.isComplete()) {
            if (hand != null) {
                settle();
            }
            if (!over) {
                deal();
            }
            return;
        }
        int seat = hand.toAct();
        if (seat == YOU && autopilot != null) {
            autopilot.decide(hand, TellRead.NONE).applyTo(hand, YOU);
            pause = thinkTime();
            flush();
            return;
        }
        if (seat < 0 || seat == YOU) {
            return;
        }
        TellRead read = tells == null ? TellRead.NONE : tells.read(hand);
        bots[seat].decide(hand, read == null ? TellRead.NONE : read).applyTo(hand, seat);
        pause = thinkTime();
        flush();
    }

    /// Your action. Answers false when it is not your turn or not legal.
    public boolean act(ActionType type, int raiseTo) {
        if (!yourTurn()) {
            return false;
        }
        int toCall = hand.toCall();
        try {
            hand.act(YOU, type, raiseTo);
        } catch (IllegalArgumentException illegal) {
            return false;
        }
        if (type == ActionType.FOLD && toCall > 0 && toCall <= level().bigBlind()) {
            heckle(Cast.YOU_FOLDED_SMALL);
        }
        if (hand.isAllIn(YOU) && type != ActionType.FOLD) {
            heckle(Cast.YOU_SHOVED);
        }
        pause = 0.3f;
        flush();
        return true;
    }

    /// Leaves the table with what you have.
    public void cashOut() {
        if (!over && hand != null && hand.isComplete() && !settled) {
            settle();
        }
        end();
    }

    // ---- inside the clock -----------------------------------------------

    private void deal() {
        button = nextWithChips(button);
        BlindLevel lv = level();
        hand = new HoldemHand(stacks.clone(), button, lv.smallBlind(), lv.bigBlind(), lv.ante(),
                new Deck(random.nextLong()));
        settled = false;
        seen = 0;
        hands++;
        for (int i = 0; i < SEATS; i++) {
            spoke[i] = false;
        }
        if (listener != null) {
            listener.handStarted(hand);
        }
        pause = 0;
        flush();
    }

    private void settle() {
        settled = true;
        int[] won = hand.winnings();
        int before = stacks[YOU];
        for (int i = 0; i < SEATS; i++) {
            stacks[i] = hand.stack(i);
        }
        if (won != null && won[YOU] > 0) {
            wins++;
            biggestPot = Math.max(biggestPot, won[YOU]);
        }
        reactToResult(won, before);
        if (listener != null) {
            listener.handOver(hand);
        }
        if (stacks[YOU] == 0 && rebuys > 0 && mode != DAILY) {
            rebuys--;
            debt += ScoreBounds.STARTING_STACK;
            stacks[YOU] = ScoreBounds.STARTING_STACK;
            heckle(Cast.YOU_REBOUGHT);
        }
        if (stacks[YOU] == 0) {
            heckle(Cast.YOU_BUSTED);
            end();
            return;
        }
        int left = 0;
        for (int i = 0; i < SEATS; i++) {
            if (stacks[i] > 0) {
                left++;
            }
        }
        if (left < 2 || (mode == DAILY && hands >= DAILY_HANDS)) {
            end();
        }
    }

    private void end() {
        if (over) {
            return;
        }
        over = true;
        if (listener != null) {
            listener.sessionOver(this);
        }
    }

    /// Hands new events to the listener and makes the table wait long
    /// enough for the view to show them.
    private void flush() {
        List<HandEvent> events = hand.events();
        float wait = 0;
        for (; seen < events.size(); seen++) {
            HandEvent e = events.get(seen);
            switch (e.kind()) {
                case DEAL_HOLE:
                    wait += 0.18f;
                    break;
                case DEAL_BOARD:
                    wait += 0.7f;
                    break;
                case SHOW:
                    wait += 0.5f;
                    break;
                case WIN:
                    wait += 1.2f;
                    break;
                default:
                    break;
            }
            if (e.kind() == HandEvent.Kind.ACTION && e.seat() != YOU) {
                react(e);
            }
            if (listener != null) {
                listener.event(hand, e);
            }
        }
        pause = Math.max(pause, wait);
        if (hand.isComplete()) {
            // Long enough to see who won before the cards go.
            pause = Math.max(pause, 2.6f);
        }
    }

    private float thinkTime() {
        // A bot that has to decide something takes longer than one checking.
        return 0.6f + random.nextInt(900) / 1000f;
    }

    private int nextWithChips(int from) {
        for (int i = 1; i <= SEATS; i++) {
            int s = (from + i + SEATS) % SEATS;
            if (stacks[s] > 0) {
                return s;
            }
        }
        return 0;
    }

    // ---- the mouths ------------------------------------------------------

    private void react(HandEvent e) {
        int seat = e.seat();
        if (hand.isAllIn(seat) && e.action() != ActionType.FOLD) {
            shoves++;
            say(seat, Cast.SHOVED, shoves >= 5 ? 1 : 3);
        } else if (e.action() == ActionType.FOLD) {
            say(seat, Cast.FOLDED, 9);
        } else if (cast[seat].smokes()) {
            say(seat, Cast.SAL_SMOKES, 7);
        }
    }

    private void reactToResult(int[] won, int youBefore) {
        if (won == null) {
            return;
        }
        int pot = 0;
        for (int w : won) {
            pot += w;
        }
        if (pot < level().bigBlind() * 10) {
            return;
        }
        for (int i = 1; i < SEATS; i++) {
            if (won[i] > 0) {
                say(i, Cast.WON_BIG, 2);
            } else if (hand.isLive(i) && !hand.hasFolded(i)) {
                say(i, Cast.LOST_BIG, 2);
            }
        }
    }

    /// One in `oneIn` times, a character says a line from `lines`; never
    /// twice in a hand.
    private void say(int seat, String[] lines, int oneIn) {
        if (seat == YOU || spoke[seat] || listener == null || random.nextInt(oneIn) != 0) {
            return;
        }
        spoke[seat] = true;
        listener.says(seat, lines[random.nextInt(lines.length)]);
    }

    /// The table has something to say about you; whoever has not spoken yet.
    private void heckle(String[] lines) {
        for (int i = 1; i < SEATS; i++) {
            int s = 1 + (i + hands) % (SEATS - 1);
            if (stacks[s] > 0 && !spoke[s]) {
                say(s, lines, 2);
                return;
            }
        }
    }
}
