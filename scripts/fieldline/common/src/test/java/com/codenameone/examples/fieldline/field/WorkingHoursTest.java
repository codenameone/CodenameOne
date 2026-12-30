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
import com.codenameone.examples.fieldline.live.LiveChannel;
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
        dayOfTheCompany();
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
        String week = "";
        for (Object window : (List<?>) before.get("week")) {
            week += (week.length() == 0 ? "" : ",")
                    + window(number(window, "day"), number(window, "start"), number(window, "end"));
        }
        try {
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
        } finally {
            // For the tests after this one.
            save(tech, before, week);
        }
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

    /// A phone in New York goes to the next day three hours before a company in
    /// Portland does.
    private void dayOfTheCompany() {
        long hour = 3600000L;
        long midnight = FieldWork.dayBegins(System.currentTimeMillis(), 0);
        // Not 24 hours earlier, when the clocks changed in between.
        long yesterday = FieldWork.dayBegins(midnight - 1, 0);
        assertEqual(yesterday + 3 * hour, FieldWork.dayBegins(midnight + hour, 3 * hour), "still yesterday there");
        assertEqual(midnight + 3 * hour, FieldWork.dayBegins(midnight + 3 * hour, 3 * hour), "and now today");
        assertEqual(midnight, FieldWork.dayBegins(midnight + hour, 0));
    }

    /// One of the technician's own, moved by the planner to where it is now since
    /// its event was made, and not on the day that is shown.
    private void anotherDay(long start) {
        final JobDto[] real = new JobDto[1];
        onEdt(() -> FieldWork.today(day -> real[0] = day.jobs().isEmpty() ? null : day.jobs().get(0),
                (status, message) -> { }));
        until(() -> real[0] != null, 20000, "a job of the day");
        final JobDto now = real[0];
        if ("COMPLETED".equals(now.status())) {
            return;
        }
        onEdt(() -> CalendarSync.sync(list(planned(now, start + 240000))));
        untilEvents(start + 240000, 1, "the event where the job was", now.title());
        onEdt(() -> CalendarSync.sync(list(job("T-5", "SCHEDULED", start))));
        untilEvents(now.plannedStart(), 1, "the event where the job is", now.title());
        untilEvents(start + 240000, 0, "and only there", now.title());
    }

    private static JobDto planned(JobDto j, long start) {
        return new JobDto(j.id(), j.title(), j.kind(), "SCHEDULED", 3, "s-1", j.siteName(), j.address(), 0, 0,
                j.customer(), "", "", "", j.description(), 60, new ArrayList<String>(), start, start + 7200000L,
                j.techId(), "", start, start + 3600000L, 0, 0, 0, 0, new ArrayList<CheckDto>(), 0, false,
                "", 0, new ArrayList<String>(), "", new ArrayList<String>(), "", "");
    }

    private void calendar() {
        // Or news of the plans made above has the day write its own jobs meanwhile.
        settled();
        onEdt(() -> {
            LiveChannel.stop();
            FieldWork.sync().stop();
        });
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
        // The last one is gone as well, and there is no other.
        onEdt(() -> CalendarSync.sync(list()));
        untilEvents(start + 120000, 0, "no event without a job");
        // One that was written before the calendar was kept with it.
        onEdt(() -> CalendarSync.sync(list(job("T-6", "SCHEDULED", start + 120000))));
        untilEvents(start + 120000, 1, "another one");
        onEdt(() -> {
            String kept = Prefs.calendarEvents();
            Prefs.setCalendarEvents(kept.substring(0, kept.indexOf('\t')) + "\n");
            CalendarSync.sync(list());
        });
        untilEvents(start + 120000, 0, "nor of an older version");
        // One that could not be deleted when it was to go is, the next time.
        onEdt(() -> CalendarSync.sync(list(job("T-7", "SCHEDULED", start + 120000))));
        untilEvents(start + 120000, 1, "one more");
        onEdt(() -> {
            String kept = Prefs.calendarEvents();
            Prefs.setCalendarLeft(kept.substring(kept.indexOf('=') + 1));
            Prefs.setCalendarEvents("");
            CalendarSync.resume();
        });
        untilEvents(start + 120000, 0, "it is gone");
        until(() -> ask(Prefs::calendarLeft).length() == 0, 20000, "and not kept in mind");
        anotherDay(start);
        // A job that is over keeps its event for as long as the account is here.
        onEdt(() -> CalendarSync.sync(list(job("T-8", "SCHEDULED", start + 120000))));
        untilEvents(start + 120000, 1, "the one that will be over");
        onEdt(() -> {
            String kept = Prefs.calendarEvents();
            Prefs.setCalendarEvents(kept.substring(0, kept.lastIndexOf('\t') + 1) + "1\n");
            CalendarSync.sync(list());
        });
        until(() -> ask(Prefs::calendarPast).length() > 0, 20000, "the event to be put aside");
        untilEvents(start + 120000, 1, "still there");
        // Somebody else has the phone now.
        onEdt(() -> Prefs.ownedBy("somebody else"));
        untilEvents(start + 120000, 0, "not that one either");
        untilEvents(start, 0, "nothing of the first one's");
        final boolean[] kept = {true};
        onEdt(() -> kept[0] = Prefs.calendarEvents() != null && Prefs.calendarEvents().length() > 0);
        assertFalse(kept[0], "nor what they were");
        onEdt(() -> Prefs.ownedBy(Session.owner()));
        onEdt(() -> {
            Prefs.setCalendarSync(false);
            CalendarSync.sync(list(job("T-4", "SCHEDULED", start + 180000)));
        });
        untilEvents(start + 180000, 0, "nothing once it is switched off");
    }

    /// Waits until `count` events of this test begin at `start`.
    private void untilEvents(long start, int count, String what) {
        untilEvents(start, count, what, "Calendar test");
    }

    private void untilEvents(final long start, final int count, String what, String title) {
        until(() -> {
            final int[] found = {-1};
            onEdt(() -> LocalCalendarSource.getInstance().queryEvents(new CalendarQuery()
                    .setStartTime(Instant.ofEpochMilli(start - 1000)).setEndTime(Instant.ofEpochMilli(start + 1000)))
                    .onResult((page, err) -> found[0] = count(page, start, title)));
            return found[0] == count;
        }, 20000, what);
    }

    private static int count(CalendarPage<CalendarEvent> page, long start, String title) {
        int out = 0;
        for (CalendarEvent event : page.getItems()) {
            if (event.getTitle().startsWith(title) && event.getStart().getDateTime().toInstant().toEpochMilli() == start) {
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
