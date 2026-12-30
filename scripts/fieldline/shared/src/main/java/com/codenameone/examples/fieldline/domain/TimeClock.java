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
import java.util.ArrayList;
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
    private final ClockRules rules;
    private final long now;

    public TimeClock(Entries entries, ClockRules rules, long now) {
        this.entries = entries;
        this.rules = rules;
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
            // A shift that was forgotten ends its work where it ends.
            openShift(techId);
            close(techId, at, false);
        }
    }

    private TimeEntry openShift(String techId) throws IOException {
        long length = rules.getAutoClockOutHours() * 3600000L;
        List<TimeEntry> open = new ArrayList<TimeEntry>();
        List<TimeEntry> shifts = new ArrayList<TimeEntry>();
        for (TimeEntry e : entries.open(techId)) {
            if (SHIFT.equals(e.getKind())) {
                shifts.add(e);
            }
        }
        long forgotten = 0;
        for (TimeEntry e : shifts) {
            // The forgotten ones first: an old one must not take the place of
            // the shift that is worked now.
            long limit = e.getStartAt() + length;
            if (now > limit) {
                end(e, limit);
                closeWork(techId, e, limit, shifts);
                forgotten = Math.max(forgotten, limit);
            } else {
                open.add(e);
            }
        }
        // Two racing clock-ins can open two shifts; the earliest stands and any
        // other closes empty. The phone and the server have to choose the same
        // one, also of two that began in the same minute.
        TimeEntry shift = null;
        for (TimeEntry e : open) {
            if (shift == null || e.getStartAt() < shift.getStartAt()
                    || e.getStartAt() == shift.getStartAt() && e.getId().compareTo(shift.getId()) < 0) {
                shift = e;
            }
        }
        for (TimeEntry e : open) {
            if (e != shift) {
                end(e, e.getStartAt());
            }
        }
        if (shift == null && forgotten != 0) {
            close(techId, forgotten, false);
        }
        return shift;
    }

    /// Ends the work of a shift that ended at `at`. Of `shifts`, in any order, work
    /// is of the last that had begun by then.
    private void closeWork(String techId, TimeEntry shift, long at, List<TimeEntry> shifts) throws IOException {
        for (TimeEntry e : entries.open(techId)) {
            boolean its = !SHIFT.equals(e.getKind()) && e.getStartAt() <= at;
            for (TimeEntry other : shifts) {
                its &= other.getStartAt() <= shift.getStartAt()
                        ? other.getStartAt() == shift.getStartAt() || shift.getStartAt() <= e.getStartAt()
                        : other.getStartAt() > e.getStartAt();
            }
            if (its) {
                end(e, at);
            }
        }
    }

    private void end(TimeEntry e, long at) throws IOException {
        e.setEndAt(Math.max(e.getStartAt(), at));
        entries.save(e);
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
                end(e, at);
            }
        }
    }

    private long round(long millis) {
        long step = Math.max(1, rules.getTimeRoundingMinutes()) * 60000L;
        return (millis + step / 2) / step * step;
    }
}
