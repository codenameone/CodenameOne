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
package com.codenameone.examples.tells.progress;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.tells.account.Lists;
import com.codenameone.examples.tells.api.AchievementDto;
import com.codenameone.examples.tells.api.ProgressApiServer;
import com.codenameone.examples.tells.domain.Profile;
import com.codenameone.examples.tells.repository.ProfileRepository;
import com.codenameone.examples.tells.repository.ScoreRunRepository;
import com.codenameone.examples.tells.run.Modes;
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
        // Aggregated in SQL: a veteran's history is thousands of runs.
        Object[] totals = runs.totalsOf(username);
        long played = num(totals[0]);
        long longest = num(totals[1]);
        long bestFace = num(totals[2]);
        long bestSolo = 0;
        long bestWins = 0;
        for (Object[] row : runs.bestsOf(username)) {
            if (Modes.SOLO.equals(row[0])) {
                bestSolo = num(row[1]);
            }
            if (Modes.TRAINER.equals(row[0])) {
                bestWins = num(row[2]);
            }
        }
        long dailyDays = runs.daysOf(username, Modes.DAILY).longValue();
        Profile p = profiles.findById(username);
        long cosmetics = p == null ? 0 : Lists.split(p.getOwned()).size();
        long outlasted = p == null ? 0 : p.getBestRoyale();
        List<AchievementDto> out = new ArrayList<AchievementDto>();
        out.add(goal("ante-up", "Ante Up", "Finish a session", played, 1));
        out.add(goal("solo-3000", "Chip Leader", "End a solo session with 3,000 chips", bestSolo, 3000));
        out.add(goal("solo-6000", "Table Captain", "Take every chip at a solo table", bestSolo, 6000));
        out.add(goal("trainer-10", "Stone Cold", "Win 10 hands in one trainer session", bestWins, 10));
        out.add(goal("face-90", "Poker Face", "Score 90 for your poker face", bestFace, 90));
        out.add(goal("grind-10m", "Grinder", "Play for 10 minutes straight", longest, 600));
        out.add(goal("daily-10", "Regular", "Play 10 Daily Deals", dailyDays, 10));
        out.add(goal("royale-10", "Survivor", "Outlast 10 players in a royale", outlasted, 10));
        out.add(goal("cosmetics-3", "High Roller", "Own 3 cosmetics", cosmetics, 3));
        return out;
    }

    private static long num(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : 0L;
    }

    private static AchievementDto goal(String id, String name, String description, long progress, long goal) {
        return new AchievementDto(id, name, description, progress >= goal, Math.min(progress, goal), goal);
    }
}
