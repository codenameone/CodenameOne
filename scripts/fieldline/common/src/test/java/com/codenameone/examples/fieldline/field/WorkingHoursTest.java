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
package com.codenameone.examples.fieldline.field;

import com.codename1.calendar.CalendarEvent;
import com.codename1.calendar.CalendarPage;
import com.codename1.calendar.CalendarQuery;
import com.codename1.calendar.LocalCalendarSource;
import com.codename1.ui.spinner.Picker;
import com.codenameone.examples.fieldline.Actor;
import com.codenameone.examples.fieldline.E2e;
import com.codenameone.examples.fieldline.Prefs;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.net.Session;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

/// The week a technician gives the planner, with a break in a day, and the jobs
/// they are given in the phone's calendar.
public class WorkingHoursTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        signIn(TECH, "Today");
        split();
        calendar();
        signOut();
        return true;
    }

    /// The seed has nobody with two windows in a day, so the server is given them
    /// first; the screen has to keep both. The day is almost a week away, where a new
    /// plan is in no other test's way.
    private void split() {
        final Actor tech = Actor.signIn(TECH);
        Map<String, Object> before = tech.get("/api/my/availability");
        final int day = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 4) % 7;
        String others = "";
        for (Object window : (List<?>) before.get("week")) {
            if (number(window, "day") != day + 1) {
                others += "," + window(number(window, "day"), number(window, "start"), number(window, "end"));
            }
        }
        save(tech, before, window(day + 1, 480, 720) + "," + window(day + 1, 780, 1020) + others);

        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("availability");
        until(() -> findByName("to-" + day + "-1") instanceof Picker, 20000, "the second window");
        assertEqual(780, ((Picker) findByName("from-" + day + "-1")).getTime());
        onEdt(() -> ((Picker) findByName("to-" + day + "-1")).setTime(960));
        click("saveAvailability");
        waitForForm("Settings");
        String after = "";
        for (Object window : (List<?>) tech.get("/api/my/availability").get("week")) {
            if (number(window, "day") == day + 1) {
                after += window(day + 1, number(window, "start"), number(window, "end"));
            }
        }
        assertEqual(window(day + 1, 480, 720) + window(day + 1, 780, 960), after, "both windows, one of them changed");
        String week = "";
        for (Object window : (List<?>) before.get("week")) {
            week += (week.length() == 0 ? "" : ",")
                    + window(number(window, "day"), number(window, "start"), number(window, "end"));
        }
        save(tech, before, week);
        back();
        waitForForm("Today");
    }

    private static int number(Object json, String key) {
        return ((Number) ((Map<?, ?>) json).get(key)).intValue();
    }

    private static String window(int day, int from, int to) {
        return "{\"day\":" + day + ",\"start\":" + from + ",\"end\":" + to + "}";
    }

    private void save(Actor tech, Map<String, Object> limits, String week) {
        Map<String, Object> saved = tech.put("/api/my/availability", "{\"week\":[" + week + "],\"maxDriveMinutes\":"
                + number(limits, "maxDriveMinutes") + ",\"maxHoursPerWeek\":" + number(limits, "maxHoursPerWeek")
                + ",\"regularHoursPerWeek\":" + number(limits, "regularHoursPerWeek") + "}");
        assertTrue(saved.containsKey("week"), "the hours were not saved");
    }

    private void calendar() {
        final long start = System.currentTimeMillis() + 3600000L;
        onEdt(() -> {
            Prefs.setCalendarSync(true);
            CalendarSync.sync(list(job("T-1", "SCHEDULED", start), job("T-2", "SCHEDULED", start)));
        });
        untilEvents(start, 2, "an event for each job");
        onEdt(() -> CalendarSync.sync(list(job("T-1", "SCHEDULED", start + 60000), job("T-2", "SCHEDULED", start))));
        untilEvents(start + 60000, 1, "the job that moved");
        untilEvents(start, 1, "the other one, once");
        onEdt(() -> CalendarSync.sync(list(job("T-1", "CANCELLED", start + 60000), job("T-2", "SCHEDULED", start))));
        untilEvents(start + 60000, 0, "no event for a cancelled job");
        // The server knows no such job, as of one that went to somebody else.
        onEdt(() -> CalendarSync.sync(list(job("T-3", "SCHEDULED", start + 120000))));
        untilEvents(start, 0, "no event for a job that is gone");
        untilEvents(start + 120000, 1, "the new one");
        onEdt(() -> {
            Prefs.setCalendarSync(false);
            CalendarSync.sync(list(job("T-4", "SCHEDULED", start + 180000)));
        });
        untilEvents(start + 180000, 0, "nothing once it is switched off");
    }

    /// Waits until `count` events of this test begin at `start`.
    private void untilEvents(final long start, final int count, String what) {
        until(() -> {
            final int[] found = {-1};
            onEdt(() -> LocalCalendarSource.getInstance().queryEvents(new CalendarQuery()
                    .setStartTime(Instant.ofEpochMilli(start - 1000)).setEndTime(Instant.ofEpochMilli(start + 1000)))
                    .onResult((page, err) -> found[0] = count(page, start)));
            return found[0] == count;
        }, 20000, what);
    }

    private static int count(CalendarPage<CalendarEvent> page, long start) {
        int out = 0;
        for (CalendarEvent event : page.getItems()) {
            if (event.getTitle().startsWith("Calendar test") && event.getStart().getDateTime().toInstant().toEpochMilli() == start) {
                out++;
            }
        }
        return out;
    }

    private static List<JobDto> list(JobDto... jobs) {
        List<JobDto> out = new ArrayList<JobDto>();
        for (JobDto job : jobs) {
            out.add(job);
        }
        return out;
    }

    private static JobDto job(String id, String status, long start) {
        return new JobDto(id, "Calendar test " + id, "REPAIR", status, 3, "s-1", "Site", "1 Main Street", 0, 0,
                "Customer", "", "", "", "", 60, new ArrayList<String>(), start, start + 7200000L,
                Session.user().techId(), "", start, start + 3600000L, 0, 0, 0, 0, new ArrayList<CheckDto>(), 0, false,
                "", 0, new ArrayList<String>(), "", new ArrayList<String>(), "", "");
    }
}
