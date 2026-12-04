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
package com.codenameone.examples.ledge.ui;

import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.Replay;
import com.codename1.io.Preferences;
import com.codenameone.examples.ledge.api.RunDto;
import com.codenameone.examples.ledge.api.RunResultDto;
import com.codenameone.examples.ledge.api.RunTicketDto;
import com.codenameone.examples.ledge.api.StartRunDto;
import com.codenameone.examples.ledge.engage.Ads;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.net.Api;
import com.codename1.appkit.Net;
import com.codenameone.examples.ledge.net.Session;
import com.codenameone.examples.ledge.play.Hud;
import com.codenameone.examples.ledge.play.LedgeView;

/// A run from the server's side: a ticket before it, the result after it.
///
/// The ticket fixes the seed the level is played with and can be spent once.
/// After the run the app sends its input log -- not its score. The server
/// replays the log through the same simulation and scores what it saw, so a
/// patched client gains nothing. A guest, or a player whose server does not
/// answer, still plays; the run is simply not submitted, and the stars are
/// kept on the device.
// tag::ledge-run-flow[]
public final class Runs {
    /// The level argument that means today's challenge.
    public static final String DAILY = "daily";

    private static final String LOCAL = "ledge.progress";

    private static String pilot;
    private static long ghostSeed;
    private static String ghostLog;

    private Runs() {
    }

    /// Drives the next run from a recorded input log instead of the player,
    /// from its very first tick. The end-to-end tests play real levels this
    /// way; the run is submitted like any other, and the server replays it
    /// like any other.
    public static void pilotNext(String log) {
        pilot = log;
    }

    /// Starts a level with a recorded run raced beside the player.
    public static void race(String level, long seed, String log) {
        ghostSeed = seed;
        ghostLog = log;
        play(level);
    }

    /// Plays a recorded run back, start to finish, with nothing submitted:
    /// the best run on a board, a friend's, or the shipped solution.
    public static void watch(int index, long seed, String log, final String who) {
        PlayForm f = new PlayForm(index, seed, false, (view, form) -> form.showResult(view, -1, who + "'s run"));
        f.getView().setAutopilot(log);
        f.show();
    }

    private static PlayForm form(int index, long seed, boolean daily, PlayForm.Outcome outcome) {
        PlayForm f = new PlayForm(index, seed, daily, outcome);
        if (pilot != null) {
            f.getView().setAutopilot(pilot);
            pilot = null;
        }
        if (ghostLog != null) {
            f.getView().race(ghostSeed, ghostLog);
            ghostLog = null;
        }
        return f;
    }

    /// Starts a level by id, or the daily challenge.
    public static void play(final String level) {
        if (Session.user() == null) {
            offline(level);
            return;
        }
        Api.runs().start(new StartRunDto(level), Net.to(ticket -> Ui.later(() -> start(ticket)),
                (status, message) -> Ui.later(() -> {
            Ui.toast("Playing offline: this run will not reach the boards.");
            offline(level);
        })));
    }

    private static void offline(String level) {
        boolean daily = DAILY.equals(level);
        long day = System.currentTimeMillis() / 86400000L;
        int index = daily ? Scoring.dailyLevel(day) : Math.max(0, LevelPack.indexOf(level));
        form(index, daily ? day : System.currentTimeMillis(), daily,
                (view, form) -> finished(view, form, null)).show();
    }

    private static void start(final RunTicketDto ticket) {
        int index = Math.max(0, LevelPack.indexOf(ticket.level()));
        form(index, ticket.seed(), ticket.daily(), (view, form) -> finished(view, form, ticket)).show();
    }

    private static void finished(final LedgeView view, final PlayForm form, RunTicketDto ticket) {
        Ads.betweenRuns(Ui.adFree());
        PlatformWorld w = view.getWorld();
        final Replay.Result local = new Replay.Result(w);
        if (local.isComplete()) {
            remember(view.getLevelIndex(), Scoring.stars(view.getLevelIndex(), local));
        }
        if (ticket == null || !local.isComplete()) {
            form.showResult(view, -1, Session.user() == null && local.isComplete()
                    ? "Sign in to put your runs on the boards" : null);
            return;
        }
        // A run whose submission fails is not kept for later: its ticket is
        // single use and short lived, so a retry after the app restarts would
        // be refused anyway. A live game that wants one would queue it here.
        RunDto run = new RunDto(ticket.token(), view.getLog().encode(), local.getTicks(), local.getHash());
        Api.runs().submit(run, Net.to(result -> Ui.later(() -> {
            Session.refreshUser(() -> { }, (s, m) -> { });
            form.showResult(view, result.accepted() ? result.stars() : -1, note(result));
        }), (status, message) -> Ui.later(() -> form.showResult(view, -1, "Not submitted: " + message))));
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
            b.append("#").append(r.rank()).append(" on the board  ");
        }
        if (r.coinsEarned() > 0) {
            b.append("+").append(r.coinsEarned()).append(" coins");
        }
        if (b.length() == 0) {
            b.append("Best ").append(Hud.format(r.best()));
        }
        return b.toString().trim();
    }

    /// Stars earned on a level, the better of the server's record and this
    /// device's.
    public static int stars(int index) {
        int best = digit(Preferences.get(LOCAL, ""), index);
        if (Session.user() != null) {
            best = Math.max(best, digit(Session.user().progress(), index));
        }
        return best;
    }

    /// Whether a level can be played: the first always, the rest once the
    /// level before has been cleared.
    public static boolean unlocked(int index) {
        return index == 0 || stars(index - 1) > 0;
    }

    /// Stars over every level.
    public static int totalStars() {
        int n = 0;
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            n += stars(i);
        }
        return n;
    }

    private static int digit(String progress, int index) {
        if (progress == null || index >= progress.length()) {
            return 0;
        }
        int d = progress.charAt(index) - '0';
        return d < 0 || d > 3 ? 0 : d;
    }

    private static void remember(int index, int stars) {
        String p = Preferences.get(LOCAL, "");
        StringBuilder b = new StringBuilder(p);
        while (b.length() < LevelPack.IDS.length) {
            b.append('0');
        }
        if (stars > digit(p, index)) {
            b.setCharAt(index, (char) ('0' + stars));
            Preferences.set(LOCAL, b.toString());
        }
    }
}
// end::ledge-run-flow[]
