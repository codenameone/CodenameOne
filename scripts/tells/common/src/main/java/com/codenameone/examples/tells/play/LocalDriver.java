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

import com.codenameone.examples.tells.poker.ActionType;
import com.codenameone.examples.tells.poker.HandEvaluator;
import com.codenameone.examples.tells.poker.HandEvent;
import com.codenameone.examples.tells.poker.HoldemHand;

/// Plays a [Table] on a [TableView]: every event of the hand becomes
/// something the view shows. It is the [Table.Listener] for a game on this
/// phone; the online driver does the same job for the server's events.
public class LocalDriver implements Table.Listener, TableView.Ticker {
    /// The screen around the table, told when the player has to act and
    /// when the session ends.
    public interface Screen {
        void yourTurn(HoldemHand hand);

        void handOver(HoldemHand hand);

        void sessionOver(Table table);
    }

    private final Table table;
    private final TableView view;
    private final Screen screen;
    private int[] streetBets = new int[Table.SEATS];
    private boolean askedThisTurn;

    public LocalDriver(Table table, TableView view, Screen screen) {
        this.table = table;
        this.view = view;
        this.screen = screen;
        table.setListener(this);
        view.setTicker(this);
        for (int i = 0; i < Table.SEATS; i++) {
            view.seat(i, i == Table.YOU ? "You" : table.cast[i].name, i == Table.YOU ? null : table.cast[i],
                    table.stack(i));
        }
    }

    public Table getTable() {
        return table;
    }

    @Override
    public void tick(float dt) {
        table.advance(dt);
        boolean mine = table.yourTurn();
        if (mine && !askedThisTurn) {
            askedThisTurn = true;
            view.turn(Table.YOU);
            if (screen != null) {
                screen.yourTurn(table.hand());
            }
        } else if (!mine && askedThisTurn) {
            askedThisTurn = false;
        }
        HoldemHand h = table.hand();
        if (h != null && !h.isComplete() && !mine && h.toAct() > 0) {
            view.turn(h.toAct());
        }
    }

    /// Your action, from the buttons.
    public boolean act(ActionType type, int raiseTo) {
        boolean ok = table.act(type, raiseTo);
        if (ok) {
            askedThisTurn = false;
            view.turn(-1);
        }
        return ok;
    }

    @Override
    public void handStarted(HoldemHand hand) {
        streetBets = new int[Table.SEATS];
        int[] stacks = new int[Table.SEATS];
        for (int i = 0; i < Table.SEATS; i++) {
            stacks[i] = hand.stack(i);
        }
        // The hand has already posted its blinds; the view is told the
        // stacks before them and sees the posts as bets.
        int[] before = stacks.clone();
        for (HandEvent e : hand.events()) {
            if (e.kind() == HandEvent.Kind.POST) {
                before[e.seat()] += e.amount();
            }
        }
        view.newHand(hand.button(), before);
    }

    @Override
    public void event(HoldemHand hand, HandEvent e) {
        int seat = e.seat();
        switch (e.kind()) {
            case POST:
                streetBets[seat] += e.amount();
                view.bet(seat, e.amount(), null);
                break;
            case DEAL_HOLE:
                for (int k = 0; k < e.cards().length; k++) {
                    view.dealHole(seat, k, seat == Table.YOU ? e.cards()[k] : null);
                }
                break;
            case DEAL_BOARD:
                streetBets = new int[Table.SEATS];
                view.dealBoard(e.cards());
                break;
            case ACTION:
                action(hand, seat, e);
                break;
            case SHOW:
                view.reveal(seat, e.cards());
                break;
            case WIN:
                view.award(seat, e.amount(), winLine(hand, seat, table.cast[seat] == null ? "You" : table.cast[seat].name));
                break;
            default:
                break;
        }
    }

    private void action(HoldemHand hand, int seat, HandEvent e) {
        ActionType a = e.action();
        if (a == ActionType.FOLD) {
            view.say(seat, "FOLD", true);
        } else if (a == ActionType.CHECK) {
            view.say(seat, "CHECK", false);
        } else if (a == ActionType.CALL) {
            streetBets[seat] += e.amount();
            view.bet(seat, e.amount(), hand.isAllIn(seat) ? "ALL IN" : "CALL");
        } else {
            int add = e.amount() - streetBets[seat];
            streetBets[seat] = e.amount();
            view.bet(seat, add, hand.isAllIn(seat) ? "ALL IN" : "RAISE " + Hud.format(e.amount()));
        }
    }

    /// "Cigar Sal wins with a flush" -- or "takes it" when nobody showed.
    public static String winLine(HoldemHand hand, int seat, String name) {
        int[] scores = hand.scores();
        boolean you = seat == Table.YOU;
        if (scores == null || scores[seat] == 0) {
            return you ? "You take it down" : name + " takes it";
        }
        return (you ? "You win with " : name + " wins with ")
                + withArticle(HandEvaluator.category(scores[seat]).label());
    }

    /// "Flush" as "a flush", "Two pair" as "two pair".
    static String withArticle(String label) {
        if (label.length() == 0) {
            return label;
        }
        char first = label.charAt(0);
        String rest = (first >= 'A' && first <= 'Z' ? (char) (first + 32) : first) + label.substring(1);
        if (label.startsWith("Two") || label.startsWith("Three") || label.startsWith("Four")
                || label.startsWith("High")) {
            return rest;
        }
        return ("AEIOU".indexOf(first) >= 0 ? "an " : "a ") + rest;
    }

    @Override
    public void says(int seat, String line) {
        view.speak(seat, line);
    }

    @Override
    public void handOver(HoldemHand hand) {
        if (screen != null) {
            screen.handOver(hand);
        }
    }

    @Override
    public void sessionOver(Table t) {
        view.turn(-1);
        if (screen != null) {
            screen.sessionOver(t);
        }
    }
}
