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

import com.codenameone.examples.tells.net.TableSocket;
import com.codenameone.examples.tells.poker.Card;
import java.util.List;
import java.util.Map;

/// Plays the server's table on a [TableView]. Each `state` frame carries
/// the events since the last one; they become the same commands the
/// [LocalDriver] gives for a game on the phone, so online and offline look
/// alike. The server numbers its seats from 0; the view always puts the
/// player at its seat 0, so every seat is turned by the player's own.
public class OnlineDriver {
    /// The screen around the table.
    public interface Screen {
        /// Your turn, with what the server says is legal.
        void yourTurn(int toCall, boolean canRaise, int minRaise, int maxRaise, int pot, int stack, int already);

        /// Not your turn any more (you acted, or the clock did).
        void notYourTurn();
    }

    private final TableView view;
    private final Screen screen;
    private String game;
    private int table = -1;
    private int hand = -1;
    private int you;
    private final String[] names = new String[TableView.SEATS];
    private int[] streetBets = new int[TableView.SEATS];
    private boolean asked;
    /// The last frame, for the top strip.
    public int left;
    public int field;
    public int smallBlind;
    public int bigBlind;
    public long clock;

    public OnlineDriver(TableView view, Screen screen) {
        this.view = view;
        this.screen = screen;
    }

    /// The view seat a server seat sits at.
    int seat(int server) {
        return ((server - you) % TableView.SEATS + TableView.SEATS) % TableView.SEATS;
    }

    /// The view seat of a name at this table, or -1.
    public int seatOf(String name) {
        for (int i = 0; i < names.length; i++) {
            if (name != null && name.equals(names[i])) {
                return i;
            }
        }
        return -1;
    }

    /// The view seat of a server seat, for chat and emotes.
    public int viewSeat(int server) {
        return server < 0 ? -1 : seat(server);
    }

    /// The server seat at a view seat.
    public int serverSeat(int viewSeat) {
        return (viewSeat + you) % TableView.SEATS;
    }

    public void state(Map<String, Object> f) {
        String g = TableSocket.str(f.get("game"));
        int t = TableSocket.num(f.get("table"));
        you = TableSocket.num(f.get("you"));
        left = TableSocket.num(f.get("left"));
        field = TableSocket.num(f.get("field"));
        smallBlind = TableSocket.num(f.get("smallBlind"));
        bigBlind = TableSocket.num(f.get("bigBlind"));
        clock = TableSocket.num(f.get("clock"));
        List<Object> seats = TableSocket.list(f.get("seats"));
        boolean newTable = g == null || !g.equals(game) || t != table;
        game = g;
        table = t;
        if (newTable) {
            hand = -1;
        }
        for (int s = 0; s < TableView.SEATS; s++) {
            Map<String, Object> m = s < seats.size() ? TableSocket.map(seats.get(s)) : null;
            int v = seat(s);
            String name = m == null ? null : TableSocket.str(m.get("name"));
            boolean changed = name == null ? names[v] != null : !name.equals(names[v]);
            if (newTable || changed) {
                names[v] = name;
                view.seat(v, v == 0 ? "You" : name, name == null || v == 0 ? null
                        : Cast.byName(name, TableSocket.bool(m.get("bot"))), m == null ? 0 : TableSocket.num(m.get("chips")));
            }
        }
        int h = TableSocket.num(f.get("hand"));
        List<Object> events = TableSocket.list(f.get("events"));
        if (h != hand && !"WAITING".equals(f.get("street"))) {
            hand = h;
            streetBets = new int[TableView.SEATS];
            int[] before = new int[TableView.SEATS];
            for (int s = 0; s < seats.size() && s < TableView.SEATS; s++) {
                Map<String, Object> m = TableSocket.map(seats.get(s));
                if (m != null) {
                    before[seat(s)] = TableSocket.num(m.get("chips")) + TableSocket.num(m.get("bet"));
                }
            }
            // Stack plus street bet is the stack before this street's bets,
            // which the events below then put back on the table one by one.
            view.newHand(seat(TableSocket.num(f.get("button"))), before);
        }
        for (Object o : events) {
            Map<String, Object> e = TableSocket.map(o);
            if (e != null) {
                event(e);
            }
        }
        String street = TableSocket.str(f.get("street"));
        boolean between = "WAITING".equals(street) || "SHOWDOWN".equals(street) || events.isEmpty() && f.get("legal") == null
                && TableSocket.num(f.get("toAct")) < 0;
        if (between) {
            for (int s = 0; s < seats.size() && s < TableView.SEATS; s++) {
                Map<String, Object> m = TableSocket.map(seats.get(s));
                if (m != null) {
                    view.sync(seat(s), TableSocket.num(m.get("chips")), TableSocket.bool(m.get("away")));
                }
            }
        }
        int toAct = TableSocket.num(f.get("toAct"));
        view.turn(toAct < 0 ? -1 : seat(toAct));
        Map<String, Object> legal = TableSocket.map(f.get("legal"));
        if (legal != null) {
            asked = true;
            Map<String, Object> me = s(seats, you);
            screen.yourTurn(TableSocket.num(legal.get("toCall")), TableSocket.bool(legal.get("canRaise")),
                    TableSocket.num(legal.get("minRaise")), TableSocket.num(legal.get("maxRaise")),
                    TableSocket.num(f.get("pot")), me == null ? 0 : TableSocket.num(me.get("chips")),
                    me == null ? 0 : TableSocket.num(me.get("bet")));
        } else if (asked) {
            asked = false;
            screen.notYourTurn();
        }
    }

    private static Map<String, Object> s(List<Object> seats, int i) {
        return i >= 0 && i < seats.size() ? TableSocket.map(seats.get(i)) : null;
    }

    private void event(Map<String, Object> e) {
        String kind = TableSocket.str(e.get("kind"));
        int v = seat(TableSocket.num(e.get("seat")));
        int amount = TableSocket.num(e.get("amount"));
        Card[] cards = cards(e.get("cards"));
        if ("POST".equals(kind)) {
            streetBets[v] += amount;
            view.bet(v, amount, null);
        } else if ("DEAL_HOLE".equals(kind)) {
            for (int k = 0; k < 2; k++) {
                view.dealHole(v, k, v == 0 && cards.length > k ? cards[k] : null);
            }
        } else if ("DEAL_BOARD".equals(kind)) {
            streetBets = new int[TableView.SEATS];
            view.dealBoard(cards);
        } else if ("ACTION".equals(kind)) {
            String a = TableSocket.str(e.get("action"));
            if ("FOLD".equals(a)) {
                view.say(v, "FOLD", true);
            } else if ("CHECK".equals(a)) {
                view.say(v, "CHECK", false);
            } else if ("CALL".equals(a)) {
                streetBets[v] += amount;
                view.bet(v, amount, "CALL");
            } else {
                int add = amount - streetBets[v];
                streetBets[v] = amount;
                view.bet(v, add, "RAISE " + Hud.format(amount));
            }
        } else if ("SHOW".equals(kind)) {
            view.reveal(v, cards);
        } else if ("WIN".equals(kind)) {
            String who = v == 0 ? "You" : names[v];
            view.award(v, amount, v == 0 ? "You take " + Hud.format(amount) : who + " takes " + Hud.format(amount));
        }
    }

    private static Card[] cards(Object o) {
        List<Object> l = TableSocket.list(o);
        Card[] out = new Card[l.size()];
        int n = 0;
        for (Object c : l) {
            if (c instanceof String) {
                try {
                    out[n++] = Card.parse((String) c);
                } catch (IllegalArgumentException bad) {
                    // Skip a card this build cannot read.
                }
            }
        }
        if (n == out.length) {
            return out;
        }
        Card[] trimmed = new Card[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }
}
