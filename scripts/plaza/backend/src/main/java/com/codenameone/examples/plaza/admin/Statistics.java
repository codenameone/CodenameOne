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
import com.codenameone.examples.plaza.repository.ContentReportRepository;
import com.codenameone.examples.plaza.repository.PostCommentRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.ProfileRepository;
import com.codenameone.examples.plaza.repository.ReactionRepository;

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
    private final PostRepository posts;
    private final PostCommentRepository comments;
    private final ReactionRepository reactions;
    private final ContentReportRepository reports;
    private final Accounts accounts;
    private final Moderation moderation;

    public Statistics(ProfileRepository profiles, PostRepository posts,
            PostCommentRepository comments, ReactionRepository reactions,
            ContentReportRepository reports, Accounts accounts, Moderation moderation) {
        this.profiles = profiles;
        this.posts = posts;
        this.comments = comments;
        this.reactions = reactions;
        this.reports = reports;
        this.accounts = accounts;
        this.moderation = moderation;
    }

    @Transactional(readOnly = true)
    public AdminStatsDto dashboard() throws IOException {
        Instant today = Instant.ofEpochMilli(Days.start(System.currentTimeMillis()));
        return new AdminStatsDto((int) profiles.count(), posts.createdSince(today).size(),
                (int) posts.count(), reactions.createdSince(today).size(),
                (int) reports.countByState("OPEN"), (int) profiles.countByFlaggedTrue());
    }

    /// How many of `times` fall on each of the `span` days from `since`.
    private static int[] perDay(List<Instant> times, long since, int span) {
        int[] out = new int[span];
        for (int iter = 0; iter < times.size(); iter++) {
            int index = (int) ((times.get(iter).toEpochMilli() - since) / Days.MILLIS);
            if (index >= 0 && index < span) {
                out[index]++;
            }
        }
        return out;
    }

    /// A row per day of the last `days` (14 when not given, at most 90), oldest
    /// first, and the activity of the period by hour of the day.
    @Transactional(readOnly = true)
    public StatsSeriesDto series(int days) throws IOException {
        int span = days < 1 ? DEFAULT_DAYS : Math.min(days, MAX_DAYS);
        long today = Days.start(System.currentTimeMillis());
        long since = today - (span - 1) * Days.MILLIS;
        Instant from = Instant.ofEpochMilli(since);
        int[] newUsers = perDay(profiles.signUps(from), since, span);
        List<Instant> written = posts.createdSince(from);
        int[] postsPerDay = perDay(written, since, span);
        int[] reactionsPerDay = perDay(reactions.createdSince(from), since, span);
        int[] commentsPerDay = perDay(comments.createdSince(from), since, span);
        List<DayStatsDto> out = new ArrayList<DayStatsDto>();
        for (int iter = 0; iter < span; iter++) {
            out.add(new DayStatsDto(Days.iso(since + iter * Days.MILLIS), postsPerDay[iter],
                    reactionsPerDay[iter], commentsPerDay[iter], newUsers[iter]));
        }
        // The posts of the period by hour of the day, in UTC.
        int[] hours = new int[24];
        for (int iter = 0; iter < written.size(); iter++) {
            long ms = written.get(iter).toEpochMilli();
            hours[(int) ((ms - Days.start(ms)) / 3600000L) % 24]++;
        }
        List<Integer> byHour = new ArrayList<Integer>();
        for (int iter = 0; iter < 24; iter++) {
            byHour.add(Integer.valueOf(hours[iter]));
        }
        return new StatsSeriesDto(out, byHour, (int) profiles.countByFlaggedTrue());
    }

    @Transactional(readOnly = true)
    public UserDetailDto user(String username) throws IOException {
        return new UserDetailDto(accounts.describe(username), 0, 0, 0, 0,
                moderation.events(username));
    }
}
