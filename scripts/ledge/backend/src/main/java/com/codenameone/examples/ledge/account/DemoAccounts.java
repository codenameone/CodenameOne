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
        friends.add(PLAYER, RIVAL);
        friends.add(PLAYER, "rival1@ledge.example");
        friends.add(PLAYER, "rival2@ledge.example");
    }

    /// Plays the first `levels` levels as `who`, the shipped solver's input on
    /// seed 1, all of them at `when`.
    private void clear(Replay.Result[] solved, String who, int levels, long when) throws IOException {
        for (int i = 0; i < levels && i < solved.length; i++) {
            if (solved[i] != null) {
                runs.record(who, i, false, SEED, LevelPack.demo(i), solved[i], when + i * 1000L);
            }
        }
    }
}
