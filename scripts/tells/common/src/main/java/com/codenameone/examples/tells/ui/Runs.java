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
package com.codenameone.examples.tells.ui;

import com.codename1.appkit.Net;
import com.codenameone.examples.tells.api.RunDto;
import com.codenameone.examples.tells.api.RunResultDto;
import com.codenameone.examples.tells.api.RunTicketDto;
import com.codenameone.examples.tells.api.StartRunDto;
import com.codenameone.examples.tells.engage.Ads;
import com.codenameone.examples.tells.net.Api;
import com.codenameone.examples.tells.net.Session;
import com.codenameone.examples.tells.play.Hud;
import com.codenameone.examples.tells.play.Table;

/// A session from the server's side: a ticket before it, the result after.
///
/// The ticket is what makes a submitted score mean anything. It is issued
/// for one mode, carries the daily seed when there is one, and can be spent
/// once; the server then holds the chips to `ScoreBounds`. A guest, or a
/// player whose server does not answer, still plays -- the session is
/// simply not submitted. The royale is not here: the server deals it.
// tag::tells-run-flow[]
public final class Runs {
    private static final String[] MODES = {"SOLO", "TRAINER", "DAILY", "ROYALE"};

    private Runs() {
    }

    public static String modeName(int mode) {
        return MODES[mode];
    }

    public static void play(final int mode) {
        if (Session.user() == null) {
            start(mode, mode == Table.DAILY ? HomeForm.dailySeed() : System.currentTimeMillis(), null, 0);
            return;
        }
        Api.runs().start(new StartRunDto(MODES[mode]), Net.to(ticket -> Ui.later(() -> withRebuys(mode, ticket)),
                (status, message) -> Ui.later(() -> {
            Ui.toast("Playing offline: this session will not reach the boards.");
            start(mode, mode == Table.DAILY ? HomeForm.dailySeed() : System.currentTimeMillis(), null, 0);
        })));
    }

    /// Spends the spare rebuys bought in the shop on this run.
    private static void withRebuys(final int mode, final RunTicketDto ticket) {
        final long seed = mode == Table.DAILY ? ticket.seed() : System.currentTimeMillis();
        Api.shop().wallet(Net.to(wallet -> {
            final int spare = wallet.rebuys();
            if (spare <= 0 || mode == Table.TRAINER) {
                Ui.later(() -> start(mode, seed, ticket, 0));
                return;
            }
            Api.shop().useRebuys(Net.to(after -> Ui.later(() -> start(mode, seed, ticket, spare)),
                    (status, message) -> Ui.later(() -> start(mode, seed, ticket, 0))));
        }, (status, message) -> Ui.later(() -> start(mode, seed, ticket, 0))));
    }

    private static void start(int mode, long seed, final RunTicketDto ticket, int rebuys) {
        String back = Session.user() == null ? null : Session.user().cardBack();
        PlayForm.Outcome done = (table, form) -> finished(table, form, ticket);
        PlayForm f = mode == Table.TRAINER ? TrainerForm.create(seed, back, done)
                : new PlayForm(mode, seed, back, done);
        f.getTable().addRebuys(rebuys);
        f.show();
    }

    private static void finished(final Table t, final PlayForm form, RunTicketDto ticket) {
        Ads.betweenRuns(Ui.adFree());
        if (ticket == null) {
            form.showOver(t, Session.user() == null ? "Sign in to put your chips on the boards" : null);
            return;
        }
        // A session whose submission fails is not kept for later: its ticket
        // is single use and short lived, so a retry after the app restarts
        // would be refused anyway.
        RunDto run = new RunDto(ticket.token(), ticket.mode(), t.score(), t.hands, t.wins, t.seconds(),
                t.faceScore);
        Api.runs().submit(run, Net.to(result -> Ui.later(() -> form.showOver(t, note(result))),
                (status, message) -> Ui.later(() -> form.showOver(t, "Not submitted: " + message))));
    }

    static String note(RunResultDto r) {
        if (!r.accepted()) {
            return r.message() == null ? "The server did not take this run" : r.message();
        }
        StringBuilder b = new StringBuilder();
        if (r.newBest()) {
            b.append("New best!  ");
        }
        if (r.rank() > 0) {
            b.append("#").append(r.rank()).append(" of all time  ");
        }
        if (r.coinsEarned() > 0) {
            b.append("+").append(r.coinsEarned()).append(" coins");
        }
        if (b.length() == 0) {
            b.append("Best ").append(Hud.format(r.best()));
        }
        return b.toString().trim();
    }
}
// end::tells-run-flow[]
