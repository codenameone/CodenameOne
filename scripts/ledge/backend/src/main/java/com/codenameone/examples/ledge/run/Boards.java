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
package com.codenameone.examples.ledge.run;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.ledge.Clock;
import com.codenameone.examples.ledge.account.Accounts;
import com.codenameone.examples.ledge.api.DailyDto;
import com.codenameone.examples.ledge.api.GhostDto;
import com.codenameone.examples.ledge.api.LeaderDto;
import com.codenameone.examples.ledge.domain.Friend;
import com.codenameone.examples.ledge.domain.Profile;
import com.codenameone.examples.ledge.domain.ScoreRun;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.repository.FriendRepository;
import com.codenameone.examples.ledge.repository.ProfileRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import java.io.IOException;
import com.codename1.orm.repository.PageRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The leaderboards: each player's best standing run of a level over a period.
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
    public List<LeaderDto> leaderboard(String asker, String level, String period) {
        String id = LevelPack.IDS[Modes.level(level)];
        List<LeaderDto> all = board(asker, id, false, Modes.period(period));
        return all.size() > TOP ? new ArrayList<LeaderDto>(all.subList(0, TOP)) : all;
    }

    /// Where `username` stands on the all-time board of `level`; 0 when not on it.
    @Transactional(readOnly = true)
    public int rank(String username, String level) {
        for (LeaderDto row : board(username, level, false, Modes.ALL)) {
            if (row.me()) {
                return row.rank();
            }
        }
        return 0;
    }

    /// Today's challenge: its level, its seed and how today's daily runs stand.
    @Transactional(readOnly = true)
    public DailyDto daily(String asker) throws IOException {
        long now = Clock.now();
        String level = LevelPack.IDS[Scoring.dailyLevel(Clock.dayOf(now) / Clock.DAY)];
        List<LeaderDto> today = board(asker, level, true, Modes.TODAY);
        long mine = 0;
        for (LeaderDto row : today) {
            if (row.me()) {
                mine = row.score();
            }
        }
        LeaderDto top = today.isEmpty() ? null : today.get(0);
        return new DailyDto(Clock.date(now), level, seeds.seedOf(now), mine, top == null ? 0 : top.score(),
                top == null ? null : top.displayName(), today.size());
    }

    /// The run to race on `level`: the best standing one, or the best of
    /// `username`, who has to be the asker or one of the asker's friends.
    @Transactional(readOnly = true)
    public GhostDto ghost(String asker, String level, String username) {
        String id = LevelPack.IDS[Modes.level(level)];
        ScoreRun best = null;
        if (username == null || username.length() == 0) {
            for (ScoreRun r : runs.board(id, false, Instant.EPOCH)) {
                Profile p = profiles.findById(r.getUsername());
                if (p != null && !Accounts.isBenched(p)) {
                    best = r;
                    break;
                }
            }
        } else {
            if (!username.equals(asker) && !isFriend(asker, username)) {
                throw new ResponseStatusException(403, "Only your own runs and your friends'");
            }
            List<ScoreRun> mine = runs.bestOf(username, id, new PageRequest(0, 1));
            best = mine.isEmpty() ? null : mine.get(0);
        }
        if (best == null) {
            throw new ResponseStatusException(404, "No run to race yet");
        }
        Profile p = profiles.findById(best.getUsername());
        return new GhostDto(id, best.getUsername(), p == null ? best.getUsername() : p.getDisplayName(),
                best.getSeed(), best.getLog(), best.getTicks(), best.getScore());
    }

    private boolean isFriend(String asker, String username) {
        for (Friend f : friends.findByUsername(asker)) {
            if (f.getFriend().equals(username)) {
                return true;
            }
        }
        return false;
    }

    /// The whole board, ranked, without the cut to [#TOP].
    List<LeaderDto> board(String asker, String level, boolean daily, String period) {
        long now = Clock.now();
        long since = Modes.WEEK.equals(period) ? Clock.weekOf(now)
                : Modes.TODAY.equals(period) ? Clock.dayOf(now) : 0;
        Set<String> circle = null;
        if (Modes.FRIENDS.equals(period)) {
            circle = new HashSet<String>();
            circle.add(asker);
            for (Friend f : friends.findByUsername(asker)) {
                circle.add(f.getFriend());
            }
        }
        Map<String, Profile> seen = new HashMap<String, Profile>();
        List<LeaderDto> out = new ArrayList<LeaderDto>();
        for (ScoreRun r : runs.board(level, daily, Instant.ofEpochMilli(since))) {
            String who = r.getUsername();
            if (seen.containsKey(who) || (circle != null && !circle.contains(who))) {
                continue;
            }
            Profile p = profiles.findById(who);
            seen.put(who, p);
            if (p == null || Accounts.isBenched(p)) {
                continue;
            }
            out.add(new LeaderDto(out.size() + 1, who, p.getDisplayName(), r.getScore(), r.getTicks(), p.getScarf(),
                    who.equals(asker)));
        }
        return out;
    }
}
