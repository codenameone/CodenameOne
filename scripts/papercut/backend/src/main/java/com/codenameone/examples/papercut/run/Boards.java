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
package com.codenameone.examples.papercut.run;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.papercut.Clock;
import com.codenameone.examples.papercut.api.DailyDto;
import com.codenameone.examples.papercut.api.LeaderDto;
import com.codenameone.examples.papercut.domain.Friend;
import com.codenameone.examples.papercut.domain.Profile;
import com.codenameone.examples.papercut.domain.ScoreRun;
import com.codenameone.examples.papercut.repository.FriendRepository;
import com.codenameone.examples.papercut.repository.ProfileRepository;
import com.codenameone.examples.papercut.repository.ScoreRunRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The leaderboards: each player's best standing run of a mode over a period.
///
/// A board is worked out from the runs on every request rather than kept as a
/// table of bests, because WEEK and TODAY are windows a stored best cannot
/// answer, and a struck run or a benched player has to vanish from all of
/// them at once. The query walks the period's runs best first and keeps each
/// player's first, which is cheap at a sample's scale; a game with millions of
/// runs would keep a per-period best table instead.
@Component
public class Boards {
    /// How many rows a board shows.
    public static final int TOP = 50;

    private final ScoreRunRepository runs;
    private final ProfileRepository profiles;
    private final FriendRepository friends;
    private final DailySeeds seeds;

    public Boards(ScoreRunRepository runs, ProfileRepository profiles, FriendRepository friends,
            DailySeeds seeds) {
        this.runs = runs;
        this.profiles = profiles;
        this.friends = friends;
        this.seeds = seeds;
    }

    @Transactional(readOnly = true)
    public List<LeaderDto> leaderboard(String asker, String mode, String period) {
        return board(asker, Modes.mode(mode), Modes.period(period), TOP);
    }

    /// Where `username` stands on the all-time board of `mode`; 0 when not on it.
    /// Counted in SQL -- the players whose best ranks ahead -- rather than by
    /// walking the board, since every run submit asks.
    @Transactional(readOnly = true)
    public int rank(String username, String mode) {
        Instant since = Instant.ofEpochMilli(0);
        Instant now = Instant.ofEpochMilli(Clock.now());
        List<ScoreRun> mine = runs.bestOf(mode, since, now, username);
        if (mine.isEmpty()) {
            return 0;
        }
        ScoreRun r = mine.get(0);
        return runs.countAhead(mode, since, now, r.getScore(), r.getCreatedAt(), r.getId()).intValue() + 1;
    }

    @Transactional(readOnly = true)
    public DailyDto daily(String asker) throws IOException {
        long now = Clock.now();
        Instant since = Instant.ofEpochMilli(Clock.dayOf(now));
        Instant at = Instant.ofEpochMilli(now);
        List<LeaderDto> today = board(asker, Modes.DAILY, Modes.TODAY, 1);
        List<ScoreRun> me = runs.bestOf(Modes.DAILY, since, at, asker);
        long mine = me.isEmpty() ? 0 : me.get(0).getScore();
        LeaderDto top = today.isEmpty() ? null : today.get(0);
        return new DailyDto(Clock.date(now), seeds.seedOf(now), mine, top == null ? 0 : top.score(),
                top == null ? null : top.displayName(), runs.countBest(Modes.DAILY, since, at).intValue());
    }

    /// The first `limit` rows of the board, ranked. The database picks each
    /// player's best run and drops benched accounts, so this reads `limit`
    /// runs and their profiles in one batch.
    List<LeaderDto> board(String asker, String mode, String period, int limit) {
        long now = Clock.now();
        long since = Modes.WEEK.equals(period) ? Clock.weekOf(now)
                : Modes.TODAY.equals(period) ? Clock.dayOf(now) : 0;
        Instant from = Instant.ofEpochMilli(since);
        Instant at = Instant.ofEpochMilli(now);
        PageRequest page = new PageRequest(0, limit);
        List<ScoreRun> best;
        if (Modes.FRIENDS.equals(period)) {
            List<String> circle = new ArrayList<String>();
            circle.add(asker);
            for (Friend f : friends.findByUsername(asker)) {
                circle.add(f.getFriend());
            }
            best = runs.bestAmong(mode, from, at, circle, page);
        } else {
            best = runs.best(mode, from, at, page);
        }
        List<String> names = new ArrayList<String>();
        for (ScoreRun r : best) {
            names.add(r.getUsername());
        }
        Map<String, Profile> profileOf = new HashMap<String, Profile>();
        if (!names.isEmpty()) {
            for (Profile p : profiles.findAllById(names)) {
                profileOf.put(p.getUsername(), p);
            }
        }
        List<LeaderDto> out = new ArrayList<LeaderDto>();
        for (ScoreRun r : best) {
            String who = r.getUsername();
            Profile p = profileOf.get(who);
            if (p == null) {
                continue;
            }
            out.add(new LeaderDto(out.size() + 1, who, p.getDisplayName(), r.getScore(), p.getQuill(),
                    who.equals(asker)));
        }
        return out;
    }
}
