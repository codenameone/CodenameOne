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

import com.codenameone.examples.tells.api.ScoreBounds;
import com.codenameone.examples.tells.poker.ActionType;
import com.codenameone.examples.tells.poker.BlindLevel;
import com.codenameone.examples.tells.poker.Card;
import com.codenameone.examples.tells.poker.Deck;
import com.codenameone.examples.tells.poker.HandEvent;
import com.codenameone.examples.tells.poker.HoldemHand;
import com.codenameone.examples.tells.poker.RoyaleRules;
import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.poker.TellRead;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// One game: a battle royale across several tables, or a private table of
/// friends. It is a plain state machine over time: [#tick] deals, lets bots
/// act, folds people whose clock ran out, busts players and moves them
/// between tables. Nothing here sends anything; it fills an [Out] that the
/// director delivers once it has let go of its lock.
final class RoyaleGame {
    /// What a tick produced: frames for people, and finished players.
    static final class Out {
        final List<String[]> frames = new ArrayList<String[]>();
        final List<Finish> finished = new ArrayList<Finish>();
        boolean over;

        void send(String username, Map<String, Object> frame) {
            frames.add(new String[] {username, com.codename1.backend.Json.write(frame)});
        }
    }

    /// A player who is out of a game, and how they did.
    static final class Finish {
        final Seated who;
        final int place;
        final String kind;
        final int field;
        final int seconds;

        Finish(Seated who, int place, String kind, int field, int seconds) {
            this.who = who;
            this.place = place;
            this.kind = kind;
            this.field = field;
            this.seconds = seconds;
        }
    }

    final String id;
    /// "ROYALE" or "PRIVATE".
    final String kind;
    final int field;
    final long startedAt;
    final Timing timing;
    private final SeededRandom random;
    private final List<Seated> players;
    private final List<Table> tables = new ArrayList<Table>();
    private int handsDealt;
    private int left;

    static final class Table {
        final int index;
        final Seated[] seats = new Seated[RoyaleRules.TABLE_SIZE];
        HoldemHand hand;
        int button;
        int handNumber;
        /// When the clock runs out for the seat to act, or when the next hand
        /// is dealt while between hands.
        long deadline;
        /// Events of the current hand already sent.
        int sentEvents;

        Table(int index) {
            this.index = index;
        }

        int count() {
            int c = 0;
            for (Seated s : seats) {
                if (s != null) {
                    c++;
                }
            }
            return c;
        }

        boolean inHand() {
            return hand != null && !hand.isComplete();
        }
    }

    RoyaleGame(String id, String kind, List<Seated> players, Timing timing, long seed, long now) {
        this.id = id;
        this.kind = kind;
        this.players = new ArrayList<Seated>(players);
        this.field = players.size();
        this.timing = timing;
        this.random = new SeededRandom(seed);
        this.startedAt = now;
        this.left = players.size();
        List<String> ids = new ArrayList<String>();
        for (Seated s : players) {
            ids.add(s.id);
        }
        List<List<String>> seating = RoyaleRules.seat(ids);
        for (int t = 0; t < seating.size(); t++) {
            Table table = new Table(t);
            tables.add(table);
            for (String pid : seating.get(t)) {
                sit(byId(pid), table);
            }
            table.deadline = now + timing.firstHandMillis;
        }
    }

    Seated byId(String pid) {
        for (Seated s : players) {
            if (s.id.equals(pid)) {
                return s;
            }
        }
        return null;
    }

    int playersLeft() {
        return left;
    }

    List<Seated> people() {
        List<Seated> out = new ArrayList<Seated>();
        for (Seated s : players) {
            if (!s.isBot()) {
                out.add(s);
            }
        }
        return out;
    }

    private void sit(Seated s, Table table) {
        for (int i = 0; i < table.seats.length; i++) {
            if (table.seats[i] == null) {
                table.seats[i] = s;
                s.table = table.index;
                s.seat = i;
                return;
            }
        }
        throw new IllegalStateException("table " + table.index + " is full");
    }

    BlindLevel level() {
        int level = RoyaleRules.stormLevel(handsDealt / Math.max(1, liveTables()), left, field);
        return RoyaleRules.level(level, 20);
    }

    private int liveTables() {
        int c = 0;
        for (Table t : tables) {
            if (t.count() > 0) {
                c++;
            }
        }
        return c;
    }

    // ---- input ---------------------------------------------------------

    /// A person's action; ignored unless it is their turn. Answers an error
    /// message for the app, or null.
    String act(String pid, String action, int amount, long now, Out out) {
        Seated s = byId(pid);
        if (s == null || s.table < 0) {
            return "You are not at a table";
        }
        Table t = tables.get(s.table);
        if (!t.inHand() || t.hand.toAct() != s.seat) {
            return "It is not your turn";
        }
        ActionType type;
        try {
            type = ActionType.valueOf(action);
        } catch (IllegalArgumentException | NullPointerException e) {
            return "Unknown action";
        }
        try {
            t.hand.act(s.seat, type, amount);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return e.getMessage();
        }
        afterAction(t, now, out);
        return null;
    }

    void setPresent(String pid, boolean present) {
        Seated s = byId(pid);
        if (s != null) {
            s.present = present;
        }
    }

    /// Who shares a table with this player, for chat and voice; empty once
    /// they are out.
    List<String> tablemates(String pid) {
        List<String> out = new ArrayList<String>();
        Seated s = byId(pid);
        if (s == null || s.table < 0) {
            return out;
        }
        for (Seated o : tables.get(s.table).seats) {
            if (o != null && !o.isBot() && !o.id.equals(pid)) {
                out.add(o.id);
            }
        }
        return out;
    }

    /// The person at `seat` of `pid`'s table, or null for a bot, an empty
    /// seat or `pid` itself. Voice is addressed by seat, so no player ever
    /// learns another's account name.
    String mateAt(String pid, int seat) {
        Seated s = byId(pid);
        if (s == null || s.table < 0) {
            return null;
        }
        Seated[] seats = tables.get(s.table).seats;
        if (seat < 0 || seat >= seats.length) {
            return null;
        }
        Seated o = seats[seat];
        return o == null || o.isBot() || o.id.equals(pid) ? null : o.id;
    }

    /// The seat `pid` sits at, or -1.
    int seatOf(String pid) {
        Seated s = byId(pid);
        return s == null || s.table < 0 ? -1 : s.seat;
    }

    // ---- time ----------------------------------------------------------

    void tick(long now, Out out) {
        for (int i = 0; i < tables.size(); i++) {
            Table t = tables.get(i);
            if (t.count() == 0) {
                continue;
            }
            if (t.inHand()) {
                Seated s = t.seats[t.hand.toAct()];
                if (s != null && s.isBot() && now >= t.deadline) {
                    s.bot.decide(t.hand, TellRead.NONE).applyTo(t.hand, s.seat);
                    afterAction(t, now, out);
                } else if (s != null && !s.isBot() && (now >= t.deadline || !s.present)) {
                    // Out of time: check if free, otherwise fold.
                    ActionType a = t.hand.toCall() == 0 ? ActionType.CHECK : ActionType.FOLD;
                    t.hand.act(s.seat, a, 0);
                    afterAction(t, now, out);
                }
            } else if (now >= t.deadline && !over()) {
                startHand(t, now, out);
            }
        }
    }

    boolean over() {
        return left <= 1;
    }

    private void startHand(Table t, long now, Out out) {
        if (t.count() < 2) {
            // Alone: wait for the rebalance to bring company or move them.
            rebalance(now, out);
            if (t.count() < 2) {
                t.deadline = now + timing.nextHandMillis;
                return;
            }
        }
        int[] stacks = new int[t.seats.length];
        for (int i = 0; i < stacks.length; i++) {
            stacks[i] = t.seats[i] == null ? 0 : t.seats[i].chips;
        }
        t.button = nextOccupied(t, t.button);
        BlindLevel b = level();
        t.hand = new HoldemHand(stacks, t.button, b.smallBlind(), b.bigBlind(), b.ante(),
                new Deck(random.nextLong()));
        t.handNumber++;
        t.sentEvents = 0;
        handsDealt++;
        for (Seated s : t.seats) {
            if (s != null) {
                s.handsPlayed++;
            }
        }
        afterAction(t, now, out);
    }

    private static int nextOccupied(Table t, int from) {
        for (int k = 1; k <= t.seats.length; k++) {
            int s = (from + k) % t.seats.length;
            if (t.seats[s] != null) {
                return s;
            }
        }
        return 0;
    }

    private void afterAction(Table t, long now, Out out) {
        if (t.hand.isComplete()) {
            for (int i = 0; i < t.seats.length; i++) {
                if (t.seats[i] != null) {
                    t.seats[i].chips = t.hand.stack(i);
                }
            }
            broadcast(t, now, out);
            bustAndBalance(t, now, out);
            t.deadline = now + timing.nextHandMillis;
        } else {
            Seated s = t.seats[t.hand.toAct()];
            t.deadline = now + (s != null && s.isBot() ? timing.botMillis(random) : timing.turnMillis);
            broadcast(t, now, out);
        }
    }

    private void bustAndBalance(Table t, long now, Out out) {
        List<Seated> busted = new ArrayList<Seated>();
        for (int i = 0; i < t.seats.length; i++) {
            Seated s = t.seats[i];
            if (s != null && s.chips <= 0) {
                busted.add(s);
            }
        }
        // Two busted in one hand share no place: the lower seat takes the
        // worse one, which is arbitrary but stable.
        int place = left;
        for (Seated s : busted) {
            t.seats[s.seat] = null;
            s.table = -1;
            s.seat = -1;
            out.finished.add(new Finish(s, place, kind, field, seconds(now)));
            place--;
            left--;
        }
        if (over()) {
            for (Seated s : players) {
                if (s.table >= 0) {
                    out.finished.add(new Finish(s, 1, kind, field, seconds(now)));
                }
            }
            out.over = true;
            return;
        }
        rebalance(now, out);
    }

    /// Applies the moves `RoyaleRules.rebalance` asks for whose source table
    /// is between hands. A player moved to a table mid-hand sits out until
    /// the next deal there.
    private void rebalance(long now, Out out) {
        int[] counts = new int[tables.size()];
        for (int i = 0; i < counts.length; i++) {
            counts[i] = tables.get(i).count();
        }
        for (int[] m : RoyaleRules.rebalance(counts)) {
            Table from = tables.get(m[0]);
            Table to = tables.get(m[1]);
            if (from.inHand() || to.count() >= RoyaleRules.TABLE_SIZE) {
                continue;
            }
            Seated mover = null;
            for (Seated s : from.seats) {
                if (s != null) {
                    mover = s;
                }
            }
            if (mover == null) {
                continue;
            }
            from.seats[mover.seat] = null;
            sit(mover, to);
            if (!mover.isBot()) {
                Map<String, Object> f = new LinkedHashMap<String, Object>();
                f.put("type", "moved");
                f.put("table", Integer.valueOf(to.index));
                out.send(mover.id, f);
            }
            broadcast(to, now, out);
        }
    }

    // ---- what people see ------------------------------------------------

    private void broadcast(Table t, long now, Out out) {
        List<HandEvent> events = t.hand == null ? new ArrayList<HandEvent>() : t.hand.events();
        for (Seated viewer : t.seats) {
            if (viewer != null && !viewer.isBot()) {
                out.send(viewer.id, state(t, viewer, now, events));
            }
        }
        t.sentEvents = events.size();
    }

    /// The table as one person may see it: their own cards, and everyone's
    /// only once shown at showdown.
    Map<String, Object> state(Table t, Seated viewer, long now, List<HandEvent> events) {
        HoldemHand h = t.hand;
        boolean showdown = h != null && h.isComplete() && h.scores() != null && anyScore(h.scores());
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("type", "state");
        f.put("game", id);
        f.put("kind", kind);
        f.put("table", Integer.valueOf(t.index));
        f.put("hand", Integer.valueOf(t.handNumber));
        f.put("you", Integer.valueOf(viewer.seat));
        f.put("left", Integer.valueOf(left));
        f.put("field", Integer.valueOf(field));
        BlindLevel b = level();
        f.put("smallBlind", Integer.valueOf(b.smallBlind()));
        f.put("bigBlind", Integer.valueOf(b.bigBlind()));
        f.put("ante", Integer.valueOf(b.ante()));
        f.put("button", Integer.valueOf(t.button));
        f.put("street", h == null ? "WAITING" : h.street().name());
        f.put("toAct", Integer.valueOf(h == null ? -1 : h.toAct()));
        f.put("clock", Long.valueOf(Math.max(0, t.deadline - now)));
        f.put("pot", Integer.valueOf(h == null ? 0 : h.potTotal()));
        f.put("board", cards(h == null ? new Card[0] : h.board()));
        List<Object> seats = new ArrayList<Object>();
        for (int i = 0; i < t.seats.length; i++) {
            Seated s = t.seats[i];
            if (s == null) {
                seats.add(null);
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            boolean dealt = h != null && h.hole(i) != null;
            m.put("name", s.name);
            m.put("bot", Boolean.valueOf(s.isBot()));
            m.put("chips", Integer.valueOf(dealt ? h.stack(i) : s.chips));
            m.put("bet", Integer.valueOf(dealt && !h.isComplete() ? h.streetBet(i) : 0));
            m.put("folded", Boolean.valueOf(dealt && h.hasFolded(i)));
            m.put("allIn", Boolean.valueOf(dealt && h.isAllIn(i)));
            m.put("dealt", Boolean.valueOf(dealt));
            m.put("away", Boolean.valueOf(!s.present));
            boolean reveal = dealt && (s == viewer || (showdown && h.isLive(i)));
            m.put("cards", reveal ? cards(h.hole(i)) : new ArrayList<Object>());
            if (h != null && h.isComplete() && h.winnings() != null) {
                m.put("won", Integer.valueOf(h.winnings()[i]));
            }
            seats.add(m);
        }
        f.put("seats", seats);
        if (h != null && !h.isComplete() && h.toAct() == viewer.seat) {
            Map<String, Object> legal = new LinkedHashMap<String, Object>();
            legal.put("toCall", Integer.valueOf(h.toCall()));
            legal.put("canRaise", Boolean.valueOf(h.canRaise()));
            legal.put("minRaise", Integer.valueOf(h.minRaiseTo()));
            legal.put("maxRaise", Integer.valueOf(h.maxRaiseTo()));
            f.put("legal", legal);
        }
        List<Object> fresh = new ArrayList<Object>();
        for (int i = t.sentEvents; i < events.size(); i++) {
            fresh.add(event(events.get(i), viewer.seat));
        }
        f.put("events", fresh);
        return f;
    }

    private static boolean anyScore(int[] scores) {
        for (int s : scores) {
            if (s != 0) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> event(HandEvent e, int viewerSeat) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("kind", e.kind().name());
        m.put("seat", Integer.valueOf(e.seat()));
        m.put("amount", Integer.valueOf(e.amount()));
        if (e.action() != null) {
            m.put("action", e.action().name());
        }
        // Hole cards travel only to their owner.
        boolean secret = e.kind() == HandEvent.Kind.DEAL_HOLE && e.seat() != viewerSeat;
        m.put("cards", secret ? new ArrayList<Object>() : cards(e.cards()));
        return m;
    }

    private static List<Object> cards(Card[] cards) {
        List<Object> out = new ArrayList<Object>();
        for (Card c : cards) {
            out.add(c.toString());
        }
        return out;
    }

    /// Seconds the game has run, for the result record.
    int seconds(long now) {
        return (int) Math.max(1, Math.min(ScoreBounds.MAX_SECONDS, (now - startedAt) / 1000));
    }
}
