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
package com.codenameone.examples.fieldline.domain;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeClockTest {
    private static final long HOUR = 3600000L;
    /// Eight in the morning of some day.
    private static final long EIGHT = 20000 * 24 * HOUR + 8 * HOUR;
    private static final String ME = "tech";

    private final List<TimeEntry> all = new ArrayList<TimeEntry>();
    private final ClockRules rules = new ClockRules();
    private boolean backwards;

    private TimeClock at(long now) {
        return new TimeClock(new TimeClock.Entries() {
            @Override
            public List<TimeEntry> open(String techId) {
                List<TimeEntry> out = new ArrayList<TimeEntry>();
                for (TimeEntry e : all) {
                    if (e.getEndAt() == 0) {
                        out.add(e);
                    }
                }
                if (backwards) {
                    Collections.reverse(out);
                }
                return out;
            }

            @Override
            public void insert(TimeEntry entry) {
                all.add(entry);
            }

            @Override
            public void save(TimeEntry entry) {
            }

            @Override
            public String nextId() {
                return "e" + all.size();
            }
        }, rules, now);
    }

    private TimeEntry shift(String id, long start) {
        return entry(id, TimeClock.SHIFT, start);
    }

    private TimeEntry entry(String id, String kind, long start) {
        TimeEntry e = new TimeEntry();
        e.setId(id);
        e.setTechId(ME);
        e.setKind(kind);
        e.setStartAt(start);
        all.add(e);
        return e;
    }

    private long limit() {
        return rules.getAutoClockOutHours() * HOUR;
    }

    @Test
    void finishingLongAfterwardsEndsTheWorkWithItsShift() throws IOException {
        at(EIGHT).jobStatus(ME, "j", Catalog.ON_SITE);
        at(EIGHT + 64 * HOUR).jobStatus(ME, "j", Catalog.COMPLETED);
        assertEquals(2, all.size());
        for (TimeEntry e : all) {
            assertEquals(EIGHT + limit(), e.getEndAt(), e.getKind());
        }
    }

    @Test
    void aForgottenShiftDoesNotTakeTheNextOnesPlace() throws IOException {
        TimeEntry old = shift("a", EIGHT);
        TimeEntry today = shift("b", EIGHT + 24 * HOUR);
        assertEquals(today.getStartAt(), at(EIGHT + 26 * HOUR).clockedInAt(ME));
        assertEquals(EIGHT + limit(), old.getEndAt());
        assertEquals(0, today.getEndAt());
    }

    /// The second shift began before the first one's hours were over.
    @Test
    void workGoesWithTheShiftItBeganIn() throws IOException {
        long second = EIGHT + limit() - 2 * HOUR;
        for (int iter = 0; iter < 2; iter++) {
            all.clear();
            backwards = iter == 1;
            shift("a", EIGHT);
            TimeEntry old = entry("b", TimeClock.JOB, EIGHT + HOUR);
            shift("c", second);
            TimeEntry work = entry("d", TimeClock.JOB, second + HOUR / 2);
            assertEquals(second, at(EIGHT + limit() + HOUR).clockedInAt(ME));
            assertEquals(EIGHT + limit(), old.getEndAt());
            assertEquals(0, work.getEndAt());
            // Forgotten as well, it ends with its own shift.
            assertEquals(0, at(EIGHT + 64 * HOUR).clockedInAt(ME));
            assertEquals(second + limit(), work.getEndAt());
        }
    }

    @Test
    void bothShiftsForgottenAtOnceEndTheirOwnWork() throws IOException {
        long second = EIGHT + limit() - 2 * HOUR;
        for (int iter = 0; iter < 2; iter++) {
            all.clear();
            backwards = iter == 1;
            shift("a", EIGHT);
            TimeEntry old = entry("b", TimeClock.JOB, EIGHT + HOUR);
            shift("c", second);
            TimeEntry work = entry("d", TimeClock.JOB, second + HOUR / 2);
            assertEquals(0, at(EIGHT + 64 * HOUR).clockedInAt(ME));
            assertEquals(EIGHT + limit(), old.getEndAt());
            assertEquals(second + limit(), work.getEndAt());
        }
    }

    @Test
    void ofTwoShiftsBegunTogetherEverybodyKeepsTheSame() throws IOException {
        for (int iter = 0; iter < 2; iter++) {
            all.clear();
            backwards = iter == 1;
            TimeEntry first = shift("a", EIGHT);
            TimeEntry second = shift("b", EIGHT);
            assertEquals(EIGHT, at(EIGHT + HOUR).clockedInAt(ME));
            assertEquals(0, first.getEndAt());
            assertEquals(EIGHT, second.getEndAt());
        }
    }
}
