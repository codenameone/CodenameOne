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
package com.codenameone.examples.lingo.learn;

import com.codenameone.examples.lingo.api.AchievementDto;
import com.codenameone.examples.lingo.domain.LearnerStats;
import java.util.ArrayList;
import java.util.List;

/// The badges, and the rule that earns each. The server alone decides: the
/// app shows what it is told, so a modified app cannot unlock anything.
public final class Badges {
    static final String LESSONS = "lessons";
    static final String STREAK = "streak";
    static final String XP = "xp";
    static final String SPOKEN = "spoken";
    static final String PERFECT = "perfect";
    static final String CERTIFICATES = "certificates";
    static final String LANGUAGES = "languages";
    static final String TIPS = "tips";

    /// One badge: what it measures, and how much of it earns the badge.
    public static final class Badge {
        final String id;
        final String title;
        final String description;
        final String icon;
        final int xp;
        final String metric;
        final int goal;

        Badge(String id, String title, String description, String icon, int xp, String metric,
                int goal) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.icon = icon;
            this.xp = xp;
            this.metric = metric;
            this.goal = goal;
        }

        AchievementDto dto(int value, long unlockedAt) {
            return new AchievementDto(id, title, description, icon, xp, unlockedAt > 0,
                    unlockedAt, Math.min(value, goal), goal);
        }
    }

    /// What a learner has done, counted for the rules.
    public static final class Counts {
        final LearnerStats stats;
        final int certificates;
        final int languages;
        final int tips;

        public Counts(LearnerStats stats, int certificates, int languages, int tips) {
            this.stats = stats;
            this.certificates = certificates;
            this.languages = languages;
            this.tips = tips;
        }

        int value(String metric) {
            if (LESSONS.equals(metric)) {
                return stats.getLessonsDone();
            }
            if (STREAK.equals(metric)) {
                return Math.max(stats.getStreak(), stats.getBestStreak());
            }
            if (XP.equals(metric)) {
                return stats.getXp();
            }
            if (SPOKEN.equals(metric)) {
                return stats.getSpoken();
            }
            if (PERFECT.equals(metric)) {
                return stats.getPerfect();
            }
            if (CERTIFICATES.equals(metric)) {
                return certificates;
            }
            if (LANGUAGES.equals(metric)) {
                return languages;
            }
            return TIPS.equals(metric) ? tips : 0;
        }
    }

    static final Badge[] ALL = {
        new Badge("first-words", "First words", "Finish your first lesson", "record_voice_over",
                10, LESSONS, 1),
        new Badge("on-fire", "On fire", "Practise three days in a row", "local_fire_department",
                20, STREAK, 3),
        new Badge("perfect-pitch", "Perfect pitch", "Score 100 on a lesson", "graphic_eq", 25,
                PERFECT, 1),
        new Badge("chatterbox", "Chatterbox", "Say 50 phrases out loud", "forum", 30, SPOKEN, 50),
        new Badge("scholar", "Scholar", "Finish ten lessons", "menu_book", 40, LESSONS, 10),
        new Badge("week-strong", "Seven days strong", "Keep a seven-day streak", "bolt", 50,
                STREAK, 7),
        new Badge("rising-star", "Rising star", "Earn 500 experience", "star", 50, XP, 500),
        new Badge("graduate", "Graduate", "Earn a certificate", "workspace_premium", 100,
                CERTIFICATES, 1),
        new Badge("polyglot", "Polyglot", "Study two languages", "translate", 60, LANGUAGES, 2),
        new Badge("patron", "Patron", "Support a creator with a tip", "volunteer_activism", 20,
                TIPS, 1),
    };

    private Badges() {
    }

    /// The badges `counts` has earned that are not in `held`.
    static List<Badge> earned(Counts counts, List<String> held) {
        List<Badge> out = new ArrayList<Badge>();
        for (Badge badge : ALL) {
            if (!held.contains(badge.id) && counts.value(badge.metric) >= badge.goal) {
                out.add(badge);
            }
        }
        return out;
    }
}
