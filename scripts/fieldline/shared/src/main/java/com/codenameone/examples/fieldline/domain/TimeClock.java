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

import java.io.IOException;
import java.util.List;

/// The technician's clock, once for the phone and the server.
///
/// A technician clocks a SHIFT in and out; the job flow records the rest
/// without being asked: setting off opens a TRAVEL span, arriving closes it
/// and opens a JOB span, finishing closes that. Setting off while off the
/// clock clocks the technician in, since they are plainly working.
///
/// Times are rounded to the company's increment when they are written, and a
/// shift left open longer than the company allows is read as ending there --
/// the forgotten clock-out every timesheet system has to answer for.
public final class TimeClock {
    public static final String SHIFT = "SHIFT";
    public static final String TRAVEL = "TRAVEL";
    public static final String JOB = "JOB";

    /// Where the entries are kept.
    public interface Entries {
        /// A technician's spans still open, oldest first.
        List<TimeEntry> open(String techId) throws IOException;

        void insert(TimeEntry entry) throws IOException;

        void save(TimeEntry entry) throws IOException;

        /// An identifier nobody has used.
        String nextId() throws IOException;
    }

    private final Entries entries;
    private final PlannerPolicy policy;
    private final long now;

    public TimeClock(Entries entries, PlannerPolicy policy, long now) {
        this.entries = entries;
        this.policy = policy;
        this.now = now;
    }

    /// When the technician's open shift began, or 0 when they are off the
    /// clock. A shift past the automatic clock-out is closed here.
    public long clockedInAt(String techId) throws IOException {
        TimeEntry shift = openShift(techId);
        return shift == null ? 0 : shift.getStartAt();
    }

    public void clock(String techId, boolean in) throws IOException {
        TimeEntry shift = openShift(techId);
        if (in) {
            if (shift == null) {
                open(techId, SHIFT, "", round(now));
            }
        } else if (shift != null) {
            close(techId, Math.max(shift.getStartAt(), round(now)), true);
        }
    }

    /// Records what a status change means for the clock.
    public void jobStatus(String techId, String jobId, String status) throws IOException {
        if (techId == null || techId.length() == 0) {
            return;
        }
        long at = round(now);
        boolean travels = Catalog.EN_ROUTE.equals(status);
        if (travels || Catalog.ON_SITE.equals(status)) {
            if (openShift(techId) == null) {
                open(techId, SHIFT, "", at);
            }
            close(techId, at, false);
            open(techId, travels ? TRAVEL : JOB, jobId, at);
        } else if (Catalog.COMPLETED.equals(status)) {
            close(techId, at, false);
        }
    }

    private TimeEntry openShift(String techId) throws IOException {
        // Two racing clock-ins can open two shifts; the earliest stands and
        // any later one closes empty.
        TimeEntry shift = null;
        for (TimeEntry e : entries.open(techId)) {
            if (!SHIFT.equals(e.getKind())) {
                continue;
            }
            if (shift == null) {
                shift = e;
            } else {
                e.setEndAt(e.getStartAt());
                entries.save(e);
            }
        }
        if (shift == null) {
            return null;
        }
        long limit = shift.getStartAt() + policy.getAutoClockOutHours() * 3600000L;
        if (now > limit) {
            close(techId, limit, true);
            return null;
        }
        return shift;
    }

    private void open(String techId, String kind, String jobId, long at) throws IOException {
        TimeEntry e = new TimeEntry();
        e.setId(entries.nextId());
        e.setTechId(techId);
        e.setKind(kind);
        e.setJobId(jobId == null ? "" : jobId);
        e.setStartAt(at);
        entries.insert(e);
    }

    private void close(String techId, long at, boolean shifts) throws IOException {
        for (TimeEntry e : entries.open(techId)) {
            if (shifts || !SHIFT.equals(e.getKind())) {
                e.setEndAt(Math.max(e.getStartAt(), at));
                entries.save(e);
            }
        }
    }

    private long round(long millis) {
        long step = Math.max(1, policy.getTimeRoundingMinutes()) * 60000L;
        return (millis + step / 2) / step * step;
    }
}
