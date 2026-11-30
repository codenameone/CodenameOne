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
package com.codenameone.examples.ledge.progress;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.ledge.api.AchievementDto;
import com.codenameone.examples.ledge.api.ProgressApiServer;
import com.codenameone.examples.ledge.domain.Profile;
import com.codenameone.examples.ledge.domain.ScoreRun;
import com.codenameone.examples.ledge.repository.ProfileRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import com.codenameone.examples.ledge.levels.LevelPack;
import java.util.ArrayList;
import java.util.List;

/// Achievements, and `ProgressApi` on the server. Nothing is stored: each is
/// worked out from the player's standing runs whenever asked, so an admin
/// striking a run takes back what it unlocked, and a new achievement counts
/// every run played before it existed.
@Component
public class Achievements implements ProgressApiServer {
    private final ScoreRunRepository runs;
    private final ProfileRepository profiles;

    public Achievements(ScoreRunRepository runs, ProfileRepository profiles) {
        this.runs = runs;
        this.profiles = profiles;
    }

    @Override
    public List<AchievementDto> achievements() throws Exception {
        return of(Caller.name());
    }

    @Transactional(readOnly = true)
    public List<AchievementDto> of(String username) {
        long coins = 0;
        long dailies = 0;
        for (ScoreRun r : runs.of(username)) {
            if (r.isDaily()) {
                dailies++;
            }
        }
        Profile p = profiles.findById(username);
        String progress = p == null ? Progress.EMPTY : p.getProgress();
        if (p != null) {
            coins = p.getCoins();
        }
        List<AchievementDto> out = new ArrayList<AchievementDto>();
        out.add(goal("first-clear", "First Light", "Reach the exit of any level", Progress.cleared(progress), 1));
        out.add(goal("clear-10", "Climber", "Clear 10 levels", Progress.cleared(progress), 10));
        out.add(goal("world-1-3star", "Meadow Master", "Earn three stars on every level of world 1",
                worldStars(progress, "1-"), worldGoal("1-")));
        out.add(goal("stars-all", "Star Collector", "Earn every star", Progress.stars(progress),
                3L * LevelPack.IDS.length));
        out.add(goal("coins-100", "Pocket Money", "Hold 100 coins", coins, 100));
        out.add(goal("daily-1", "Daily Climber", "Play a daily challenge", dailies, 1));
        return out;
    }

    /// Stars earned in the world whose level ids start with `prefix`.
    private static long worldStars(String progress, String prefix) {
        long total = 0;
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            if (LevelPack.IDS[i].startsWith(prefix)) {
                total += Progress.at(progress, i);
            }
        }
        return total;
    }

    private static long worldGoal(String prefix) {
        long total = 0;
        for (String id : LevelPack.IDS) {
            if (id.startsWith(prefix)) {
                total += 3;
            }
        }
        return total;
    }

    private static AchievementDto goal(String id, String name, String description, long progress, long goal) {
        return new AchievementDto(id, name, description, progress >= goal, Math.min(progress, goal), goal);
    }
}
