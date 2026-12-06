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
package com.codenameone.examples.plaza.admin;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.Days;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.account.Moderation;
import com.codenameone.examples.plaza.api.AdminStatsDto;
import com.codenameone.examples.plaza.api.DayStatsDto;
import com.codenameone.examples.plaza.api.StatsSeriesDto;
import com.codenameone.examples.plaza.api.UserDetailDto;
import com.codenameone.examples.plaza.repository.ProfileRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// The numbers the console's dashboard and account pages show.
@Component
public class Statistics {
    static final int DEFAULT_DAYS = 14;
    static final int MAX_DAYS = 90;

    private final ProfileRepository profiles;
    private final Accounts accounts;
    private final Moderation moderation;

    public Statistics(ProfileRepository profiles, Accounts accounts, Moderation moderation) {
        this.profiles = profiles;
        this.accounts = accounts;
        this.moderation = moderation;
    }

    @Transactional(readOnly = true)
    public AdminStatsDto dashboard() throws IOException {
        return new AdminStatsDto((int) profiles.count(), 0, 0, 0, 0,
                (int) profiles.countByFlaggedTrue());
    }

    /// A row per day of the last `days` (14 when not given, at most 90), oldest
    /// first, and the activity of the period by hour of the day.
    @Transactional(readOnly = true)
    public StatsSeriesDto series(int days) throws IOException {
        int span = days < 1 ? DEFAULT_DAYS : Math.min(days, MAX_DAYS);
        long today = Days.start(System.currentTimeMillis());
        long since = today - (span - 1) * Days.MILLIS;
        int[] newUsers = new int[span];
        List<Instant> signUps = profiles.signUps(Instant.ofEpochMilli(since));
        for (int iter = 0; iter < signUps.size(); iter++) {
            int index = (int) ((signUps.get(iter).toEpochMilli() - since) / Days.MILLIS);
            if (index >= 0 && index < span) {
                newUsers[index]++;
            }
        }
        List<DayStatsDto> out = new ArrayList<DayStatsDto>();
        for (int iter = 0; iter < span; iter++) {
            out.add(new DayStatsDto(Days.iso(since + iter * Days.MILLIS), 0, 0, 0,
                    newUsers[iter]));
        }
        List<Integer> byHour = new ArrayList<Integer>();
        for (int iter = 0; iter < 24; iter++) {
            byHour.add(Integer.valueOf(0));
        }
        return new StatsSeriesDto(out, byHour, (int) profiles.countByFlaggedTrue());
    }

    @Transactional(readOnly = true)
    public UserDetailDto user(String username) throws IOException {
        return new UserDetailDto(accounts.describe(username), 0, 0, 0, 0,
                moderation.events(username));
    }
}
