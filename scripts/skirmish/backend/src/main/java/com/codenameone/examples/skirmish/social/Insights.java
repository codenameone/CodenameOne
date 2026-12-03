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
package com.codenameone.examples.skirmish.social;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.skirmish.Clock;
import com.codenameone.examples.skirmish.account.Accounts;
import com.codenameone.examples.skirmish.api.ConditionDto;
import com.codenameone.examples.skirmish.api.NameCountDto;
import com.codenameone.examples.skirmish.api.PlayerDto;
import com.codenameone.examples.skirmish.api.QueryDto;
import com.codenameone.examples.skirmish.api.QueryResultDto;
import com.codenameone.examples.skirmish.api.InsightsDto;
import com.codenameone.examples.skirmish.domain.MatchRecord;
import com.codenameone.examples.skirmish.domain.Profile;
import com.codenameone.examples.skirmish.domain.Referral;
import com.codenameone.examples.skirmish.domain.StorePurchase;
import com.codenameone.examples.skirmish.repository.MatchRecordRepository;
import com.codenameone.examples.skirmish.repository.ProfileRepository;
import com.codenameone.examples.skirmish.repository.ReferralRepository;
import com.codenameone.examples.skirmish.repository.StorePurchaseRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// The console's reports and its query tool, read from the game's own
/// records: accounts, finished battles, store purchases and invites.
///
/// These are the numbers the game can answer about itself. What players do
/// inside the app -- screens, taps, sessions, invite shares, push opens -- is
/// reported by the app to Codename One analytics and read there.
// tag::skirmish-insights[]
@Component
public class Insights {
    public static final int MAX_DAYS = 90;
    /// How many matching players a query lists; the count covers them all.
    public static final int LISTED = 50;

    /// Players read per keyset page when a sweep has to see every player.
    public static final int PAGE = 500;
    private static final int[] RETURNED_AFTER = {1, 7, 30};
    private static final int[] BANDS = {0, 100, 300, 600, 1000};

    private final ProfileRepository profiles;
    private final MatchRecordRepository matches;
    private final StorePurchaseRepository purchases;
    private final ReferralRepository referrals;
    private final Accounts accounts;

    public Insights(ProfileRepository profiles, MatchRecordRepository matches, StorePurchaseRepository purchases,
            ReferralRepository referrals, Accounts accounts) {
        this.profiles = profiles;
        this.matches = matches;
        this.purchases = purchases;
        this.referrals = referrals;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public InsightsDto report(int days) {
        int n = days < 1 ? 1 : days > MAX_DAYS ? MAX_DAYS : days;
        long now = Clock.now();
        long first = Clock.dayOf(now) - (n - 1) * Clock.DAY;
        // One keyset sweep over the players, a page at a time, folding every
        // per-player figure as it goes; nothing holds the whole table.
        int[] joined = new int[n];
        int total = 0;
        int played = 0;
        int won = 0;
        int[] cohort = new int[RETURNED_AFTER.length];
        int[] back = new int[RETURNED_AFTER.length];
        int[] bandCounts = new int[BANDS.length];
        String cursor = "";
        List<Profile> page;
        while (!(page = profiles.after(cursor, new PageRequest(0, PAGE))).isEmpty()) {
            cursor = page.get(page.size() - 1).getUsername();
            for (Profile p : page) {
                total++;
                bump(joined, first, p.getCreatedAt().toEpochMilli());
                if (p.getWins() + p.getLosses() + p.getDraws() > 0) {
                    played++;
                }
                if (p.getWins() > 0) {
                    won++;
                }
                retention(p, now, cohort, back);
                bandCounts[band(p)]++;
            }
        }
        int[] battles = new int[n];
        List<Set<String>> fought = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fought.add(new HashSet<String>());
        }
        for (MatchRecord m : matches.since(Instant.ofEpochMilli(first))) {
            int d = dayIndex(first, m.getEndedAt().toEpochMilli(), n);
            if (d >= 0) {
                battles[d]++;
                fought.get(d).add(m.getPlayer0());
                fought.get(d).add(m.getPlayer1());
            }
        }
        int[] active = new int[n];
        for (int i = 0; i < n; i++) {
            // A bot is a match's second side, not a player.
            if (!fought.get(i).isEmpty()) {
                fought.get(i).retainAll(existing(fought.get(i)));
            }
            active[i] = fought.get(i).size();
        }
        int[] gems = new int[n];
        List<StorePurchase> sales = purchases.since(Instant.EPOCH);
        Set<String> paid = new HashSet<>();
        for (StorePurchase s : sales) {
            int d = dayIndex(first, s.getCreatedAt().toEpochMilli(), n);
            if (d >= 0) {
                gems[d] += s.getGems();
            }
            paid.add(s.getUsername());
        }
        Set<String> inviters = new HashSet<>();
        for (Referral r : referrals.findAll()) {
            inviters.add(r.getInviter());
        }
        List<NameCountDto> funnel = new ArrayList<>();
        funnel.add(new NameCountDto("Joined", total));
        funnel.add(new NameCountDto("Played", played));
        funnel.add(new NameCountDto("Won", won));
        funnel.add(new NameCountDto("Paid", paid.size()));
        funnel.add(new NameCountDto("Invited", inviters.size()));
        return new InsightsDto(first, list(active), list(joined), list(battles), list(gems), funnel,
                retention(cohort, back), bands(bandCounts));
    }

    /// Of the players who joined at least N days ago, the share seen N days
    /// or more after joining. The server keeps when a player was last seen,
    /// not every visit, so this is "came back at least once that late".
    private static void retention(Profile p, long now, int[] cohort, int[] back) {
        for (int i = 0; i < RETURNED_AFTER.length; i++) {
            long span = RETURNED_AFTER[i] * Clock.DAY;
            if (p.getCreatedAt().toEpochMilli() <= now - span) {
                cohort[i]++;
                if (p.getLastSeen().toEpochMilli() - p.getCreatedAt().toEpochMilli() >= span) {
                    back[i]++;
                }
            }
        }
    }

    private static List<NameCountDto> retention(int[] cohort, int[] back) {
        List<NameCountDto> out = new ArrayList<>();
        for (int i = 0; i < RETURNED_AFTER.length; i++) {
            out.add(new NameCountDto("Day " + RETURNED_AFTER[i], cohort[i] == 0 ? 0 : back[i] * 100 / cohort[i]));
        }
        return out;
    }

    private static int band(Profile p) {
        int b = 0;
        while (b + 1 < BANDS.length && p.getTrophies() >= BANDS[b + 1]) {
            b++;
        }
        return b;
    }

    private static List<NameCountDto> bands(int[] counts) {
        List<NameCountDto> out = new ArrayList<>();
        for (int b = 0; b < BANDS.length; b++) {
            out.add(new NameCountDto(b + 1 < BANDS.length ? BANDS[b] + "-" + (BANDS[b + 1] - 1) : BANDS[b] + "+",
                    counts[b]));
        }
        return out;
    }

    /// The players meeting every condition: how many, and the first
    /// [#LISTED] of them, the longest away first.
    @Transactional(readOnly = true)
    public QueryResultDto query(QueryDto q) {
        Audience audience = audience(q == null ? null : q.conditions());
        // Page through the players, counting every match and keeping only the
        // first LISTED by the order below; the comparator is total (usernames
        // are unique), so the kept head equals sorting the whole match set.
        Comparator<Profile> order = (a, b) -> a.getLastSeen().isBefore(b.getLastSeen()) ? -1
                : a.getLastSeen().isAfter(b.getLastSeen()) ? 1 : a.getUsername().compareTo(b.getUsername());
        List<Profile> found = new ArrayList<>();
        int count = 0;
        String cursor = "";
        List<Profile> page;
        while (!(page = profiles.after(cursor, new PageRequest(0, PAGE))).isEmpty()) {
            cursor = page.get(page.size() - 1).getUsername();
            List<Profile> hit = audience.filter(page);
            count += hit.size();
            found.addAll(hit);
            Collections.sort(found, order);
            while (found.size() > LISTED) {
                found.remove(found.size() - 1);
            }
        }
        List<PlayerDto> listed = new ArrayList<>();
        for (int i = 0; i < found.size() && i < LISTED; i++) {
            listed.add(accounts.toDto(found.get(i)));
        }
        return new QueryResultDto(count, listed);
    }

    /// The audience for a list of conditions, with the purchases and invites
    /// the conditions may ask about.
    public Audience audience(List<ConditionDto> conditions) {
        Audience.check(conditions);
        return Audience.of(conditions, purchases.since(Instant.EPOCH), referrals.findAll());
    }
    // end::skirmish-insights[]

    private static void bump(int[] series, long first, long at) {
        int d = dayIndex(first, at, series.length);
        if (d >= 0) {
            series[d]++;
        }
    }

    private static int dayIndex(long first, long at, int n) {
        if (at < first) {
            return -1;
        }
        long d = (at - first) / Clock.DAY;
        return d >= n ? -1 : (int) d;
    }

    private static List<Integer> list(int[] values) {
        List<Integer> out = new ArrayList<>();
        for (int v : values) {
            out.add(v);
        }
        return out;
    }

    /// The bound `in` list is chunked: a busy day's players can exceed the
    /// database's bind-parameter cap. Membership is per name, so the union
    /// of the chunks is exactly the unchunked answer.
    private static final int IN_CHUNK = 500;

    private Set<String> existing(Set<String> names) {
        Set<String> out = new HashSet<String>();
        List<String> chunk = new ArrayList<String>(Math.min(names.size(), IN_CHUNK));
        for (String name : names) {
            chunk.add(name);
            if (chunk.size() == IN_CHUNK) {
                out.addAll(profiles.existing(chunk));
                chunk.clear();
            }
        }
        if (!chunk.isEmpty()) {
            out.addAll(profiles.existing(chunk));
        }
        return out;
    }
}
