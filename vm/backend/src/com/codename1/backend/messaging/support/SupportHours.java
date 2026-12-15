/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.backend.messaging.support;

import java.util.Calendar;
import java.util.TimeZone;

/// When the team answers: a weekly schedule in one time zone. Outside it,
/// and while [SupportService#setQuietMode(boolean)] is on, visitors are told
/// the team is away and when it is back, the assistant keeps answering, a
/// request for a person asks for an email address so the reply can follow
/// them. Agents are still alerted outside the hours; quiet mode is what stops
/// the alerts, and those are not sent later when it ends.
///
/// ```java
/// desk.setHours(new SupportHours("Europe/Berlin")
///         .weekdays(9 * 60, 17 * 60)
///         .day(Calendar.SATURDAY, 10 * 60, 13 * 60));
/// ```
public final class SupportHours {
    private final TimeZone zone;
    /// minutes from midnight, per Calendar day (1 = Sunday); -1 = closed
    private final int[] open = new int[8];
    private final int[] close = new int[8];

    /// A schedule, closed every day until days are added.
    ///
    /// #### Parameters
    ///
    /// - `timeZone`: an id such as `America/New_York`
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a zone id the runtime does not know,
    ///   which would otherwise silently mean GMT
    public SupportHours(String timeZone) {
        zone = TimeZone.getTimeZone(timeZone);
        if ("GMT".equals(zone.getID()) && !"GMT".equals(timeZone) && !"UTC".equals(timeZone)) {
            throw new IllegalArgumentException("unknown time zone " + timeZone);
        }
        for (int i = 0; i < open.length; i++) {
            open[i] = -1;
            close[i] = -1;
        }
    }

    /// Opens one day of the week.
    ///
    /// #### Parameters
    ///
    /// - `calendarDay`: [Calendar#SUNDAY] to [Calendar#SATURDAY]
    ///
    /// - `fromMinute`: minutes after midnight the team starts
    ///
    /// - `toMinute`: minutes after midnight it stops, after `fromMinute`
    ///
    /// #### Returns
    ///
    /// this schedule
    public SupportHours day(int calendarDay, int fromMinute, int toMinute) {
        if (calendarDay < Calendar.SUNDAY || calendarDay > Calendar.SATURDAY || fromMinute < 0
                || toMinute > 24 * 60 || toMinute <= fromMinute) {
            throw new IllegalArgumentException("bad hours for day " + calendarDay);
        }
        open[calendarDay] = fromMinute;
        close[calendarDay] = toMinute;
        return this;
    }

    /// Opens Monday to Friday with the same hours.
    public SupportHours weekdays(int fromMinute, int toMinute) {
        for (int d = Calendar.MONDAY; d <= Calendar.FRIDAY; d++) {
            day(d, fromMinute, toMinute);
        }
        return this;
    }

    /// The schedule's time zone.
    public TimeZone getTimeZone() {
        return zone;
    }

    /// Whether the team is in at `time`.
    public boolean isOpen(long time) {
        Calendar c = Calendar.getInstance(zone);
        c.setTime(new java.util.Date(time));
        int d = c.get(Calendar.DAY_OF_WEEK);
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        return open[d] >= 0 && m >= open[d] && m < close[d];
    }

    /// When the team is next in, at or after `time`, or 0 for a schedule with
    /// no open day.
    public long nextOpen(long time) {
        if (isOpen(time)) {
            return time;
        }
        // Wall-clock opening times: an opening inside the hour a daylight
        // saving change repeats resolves to one of its two instants, and one
        // inside the skipped hour to the hour after. Schedules open at office
        // hours, not between 01:00 and 03:00, so this is not worth a second
        // pass over both instants.
        Calendar c = Calendar.getInstance(zone);
        c.setTime(new java.util.Date(time));
        int nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        for (int i = 0; i < 8; i++) {
            int d = c.get(Calendar.DAY_OF_WEEK);
            if (open[d] >= 0 && (i > 0 || open[d] > nowMin)) {
                c.set(Calendar.HOUR_OF_DAY, open[d] / 60);
                c.set(Calendar.MINUTE, open[d] % 60);
                c.set(Calendar.SECOND, 0);
                c.set(Calendar.MILLISECOND, 0);
                return c.getTime().getTime();
            }
            // from noon, a day later is always the next calendar day, even
            // across a daylight saving change of 23 or 25 hours
            c.set(Calendar.HOUR_OF_DAY, 12);
            c.set(Calendar.MINUTE, 0);
            c.setTime(new java.util.Date(c.getTime().getTime() + 24L * 3600000L));
        }
        return 0;
    }
}
