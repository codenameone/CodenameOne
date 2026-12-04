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
package com.codenameone.examples.ledge.account;

import com.codename1.backend.Config;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Value;
import com.codenameone.examples.ledge.Clock;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.admin.Flags;
import com.codenameone.examples.ledge.friends.Friends;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.run.Runs;
import java.io.IOException;

/// The accounts a development server starts with: a player and a rival to
/// compare scores, a player with a flagged run for the console to find, an
/// admin, and a field of rivals who have cleared different stretches of the
/// level pack, some this week and some today, so every board, every ghost and
/// the daily have something on them.
///
/// Every run is real: the level's shipped solver input (`LevelPack.demo`),
/// replayed through `Scoring` on seed 1 exactly as a submitted run is.
/// Anywhere else only the admin is made, and only when `ledge.admin.email`
/// and `ledge.admin.password` say who.
@Component
public class DemoAccounts {
    public static final String PLAYER = "player@ledge.example";
    public static final String RIVAL = "rival@ledge.example";
    public static final String TROUBLE = "trouble@ledge.example";
    public static final String ADMIN = "admin@ledge.example";
    public static final String PASSWORD = "ledge-demo";

    /// The seed the shipped solver inputs finish every level on.
    private static final long SEED = 1;

    private static final String[] FIELD = {
        "Hopper", "Wren", "Cinder", "Moss", "Pip", "Bramble", "Skye", "Flint",
        "Juniper", "Rook", "Tumble", "Sorrel", "Kestrel", "Nettle", "Ash"
    };

    private final Accounts accounts;
    private final Runs runs;
    private final Friends friends;
    private final Flags flags;
    private final Config config;
    private final String adminEmail;
    private final String adminPassword;

    public DemoAccounts(Accounts accounts, Runs runs, Friends friends, Flags flags, Config config,
            @Value("${ledge.admin.email:}") String adminEmail,
            @Value("${ledge.admin.password:}") String adminPassword) {
        this.accounts = accounts;
        this.runs = runs;
        this.friends = friends;
        this.flags = flags;
        this.config = config;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @PostConstruct
    public void seed() throws IOException {
        if (!config.isDevelopmentProfile()) {
            if (adminEmail.length() > 0 && adminPassword.length() >= 8
                    && !accounts.exists(Accounts.email(adminEmail))) {
                accounts.create(Accounts.email(adminEmail), adminPassword, "Administrator", true);
            }
            return;
        }
        if (accounts.exists(PLAYER)) {
            // Seeded on an earlier start against a database that kept it.
            return;
        }
        long now = Clock.now();
        accounts.create(PLAYER, PASSWORD, "Riley", false);
        accounts.create(RIVAL, PASSWORD, "Morgan", false);
        accounts.create(ADMIN, PASSWORD, "Editor in Chief", true);
        accounts.create(TROUBLE, PASSWORD, "Too Sharp", false);
        Replay.Result[] solved = new Replay.Result[LevelPack.IDS.length];
        for (int i = 0; i < solved.length; i++) {
            String demo = LevelPack.demo(i);
            Replay.Result r = demo.length() == 0 ? null : Scoring.replay(i, SEED, demo);
            solved[i] = r != null && r.isComplete() ? r : null;
        }
        clear(solved, PLAYER, 5, now - 3 * Clock.DAY);
        // Enough for a first scarf, so the shop can be tried straight away.
        accounts.grant(PLAYER, 300);
        clear(solved, RIVAL, 7, now - 2 * 60 * 60 * 1000L);
        clear(solved, TROUBLE, 2, now - 30 * 60 * 1000L);
        flags.report(TROUBLE, "Reported by other players");
        for (int i = 0; i < FIELD.length; i++) {
            String who = "rival" + (i + 1) + "@ledge.example";
            accounts.create(who, PASSWORD, FIELD[i], false);
            // An old player, one active this week, or one who played today.
            long[] ages = {20 * Clock.DAY, 2 * Clock.DAY, 60 * 60 * 1000L};
            clear(solved, who, 1 + i % solved.length, now - ages[i % ages.length] - i * 60000L);
        }
        attempts(solved, now);
        friends.add(PLAYER, RIVAL);
        friends.add(PLAYER, "rival1@ledge.example");
        friends.add(PLAYER, "rival2@ledge.example");
    }

    /// Plays the first `levels` levels as `who`, the shipped solver's input on
    /// seed 1, all of them at `when`.
    private void clear(Replay.Result[] solved, String who, int levels, long when) throws IOException {
        for (int i = 0; i < levels && i < solved.length; i++) {
            if (solved[i] != null) {
                // The solver's route with a pause that differs per player
                // and level, so a board ranks a spread of times rather than
                // one run repeated. The routes are frame-tight -- a pause at
                // the spawn meets every enemy late -- so the pause goes at the
                // last place along the route where standing still is safe,
                // found by trying points back from the exit.
                int wait = 15 + ((who.hashCode() ^ (i * 7919)) & 0x7fffffff) % 136;
                int[] route = InputLog.decode(LevelPack.demo(i), Scoring.MAX_TICKS).toArray();
                String encoded = LevelPack.demo(i);
                Replay.Result r = solved[i];
                for (int at = route.length - 10; at > 0 && route.length - at < 1200; at -= 20) {
                    InputLog log = new InputLog();
                    for (int t = 0; t < at; t++) {
                        log.add(route[t]);
                    }
                    for (int t = 0; t < wait; t++) {
                        log.add(0);
                    }
                    for (int t = at; t < route.length; t++) {
                        log.add(route[t]);
                    }
                    Replay.Result paused = Scoring.replay(i, SEED, log.encode());
                    if (paused != null && paused.isComplete()) {
                        encoded = log.encode();
                        r = paused;
                        break;
                    }
                }
                runs.record(who, i, false, SEED, encoded, r, when + i * 1000L);
            }
        }
    }

    /// Runs that died, for the console's death map: each follows the solver's
    /// route for a while, then holds right and jumps blindly until the lives
    /// run out, so the deaths land on the real hazards of the level.
    private void attempts(Replay.Result[] solved, long now) throws IOException {
        for (int i = 0; i < 5 && i < solved.length; i++) {
            String demo = LevelPack.demo(i);
            if (solved[i] == null || demo.length() == 0) {
                continue;
            }
            int[] route = InputLog.decode(demo, Scoring.MAX_TICKS).toArray();
            for (int k = 1; k <= 12; k++) {
                InputLog log = new InputLog();
                int follow = route.length * k / 14;
                for (int t = 0; t < follow; t++) {
                    log.add(route[t]);
                }
                for (int t = 0; t < 1800; t++) {
                    log.add(Input.RIGHT | (t % 40 < 12 ? Input.JUMP : 0));
                }
                String encoded = log.encode();
                Replay.Result r = Scoring.replay(i, SEED, encoded);
                if (r != null && !r.isComplete()) {
                    runs.attempt("demo-" + k, i, SEED, encoded, r, now - k * 60000L);
                }
            }
        }
    }
}
