package com.codenameone.examples.fieldline.field;

import com.codename1.calendar.CalendarAccess;
import com.codename1.calendar.CalendarAuthorizationStatus;
import com.codename1.calendar.CalendarDateTime;
import com.codename1.calendar.CalendarError;
import com.codename1.calendar.CalendarEvent;
import com.codename1.calendar.CalendarException;
import com.codename1.calendar.CalendarInfo;
import com.codename1.calendar.CalendarMutationScope;
import com.codename1.calendar.CalendarPage;
import com.codename1.calendar.CalendarSource;
import com.codename1.calendar.LocalCalendarSource;
import com.codename1.io.Log;
import com.codenameone.examples.fieldline.Prefs;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Ui;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Puts a technician's planned jobs into the phone's own calendar.
///
/// The event made for each job is remembered on this device as
/// `jobId=eventId`, with the calendar and the end of each, so a job the planner moved updates its event in place
/// instead of adding a second one.
public final class CalendarSync {
    private static boolean asked;
    private static boolean allowed;
    /// Whether events are being written, and the jobs to go on with after them.
    private static boolean busy;
    private static List<JobDto> next;
    /// What each event was written from, by job: a day is shown far more often than
    /// it changes.
    private static final Map<String, String> WRITTEN = new HashMap<String, String>();

    private CalendarSync() {
    }

    /// The switch in Settings was turned on: ask the platform for access now,
    /// while the user is looking at why.
    public static void request() {
        CalendarSource source = LocalCalendarSource.getInstance();
        if (!source.isAvailable()) {
            Ui.say("This device has no calendar the app can write to");
            Prefs.setCalendarSync(false);
            return;
        }
        ask(source, () -> { }, () -> {
            Prefs.setCalendarSync(false);
            Ui.say("Calendar access was not allowed");
        });
    }

    /// Full access: with less, a phone neither says which calendars there are nor
    /// finds an event again to change it.
    private static void ask(CalendarSource source, Runnable yes, Runnable no) {
        asked = true;
        source.requestAuthorization(CalendarAccess.EVENTS_FULL).onResult((status, err) -> {
            allowed = err == null && status == CalendarAuthorizationStatus.FULL;
            (allowed ? yes : no).run();
        });
    }

    /// Writes or updates an event for each of `jobs` that is planned.
    public static void sync(final List<JobDto> jobs) {
        if (!Prefs.calendarSync() || jobs == null || jobs.isEmpty()) {
            return;
        }
        final CalendarSource source = LocalCalendarSource.getInstance();
        if (!source.isAvailable()) {
            return;
        }
        if (!asked) {
            ask(source, () -> sync(jobs), () -> { });
            return;
        }
        if (!allowed) {
            return;
        }
        if (busy) {
            // Or two of them would each add an event for the same new job.
            next = jobs;
            return;
        }
        busy = true;
        final String owner = Session.owner();
        source.listCalendars(CalendarInfo.ContentType.EVENTS, null).onResult((page, err) -> {
            String calendar = err == null ? choose(page) : null;
            if (calendar == null) {
                if (err != null) {
                    Log.e(err);
                }
                done();
            } else {
                write(source, owner, calendar, jobs, 0);
            }
        });
    }

    /// The user's main calendar, or else one that can be written to. Of several the
    /// same one each time, in whatever order they come: events would move.
    private static String choose(CalendarPage<CalendarInfo> page) {
        CalendarInfo out = null;
        for (CalendarInfo info : page.getItems()) {
            if (!info.isReadOnly() && (out == null || info.isPrimary() && !out.isPrimary()
                    || info.isPrimary() == out.isPrimary() && info.getId().compareTo(out.getId()) < 0)) {
                out = info;
            }
        }
        return out == null ? null : out.getId();
    }

    private static void done() {
        busy = false;
        List<JobDto> more = next;
        next = null;
        if (more != null) {
            sync(more);
        }
    }

    /// Whether this goes on: the switch is on, and `owner` is still signed in.
    private static boolean isFor(String owner) {
        return Prefs.calendarSync() && owner != null && owner.equals(Session.owner());
    }

    /// One after the other, from `at` on.
    private static void write(final CalendarSource source, final String owner, final String calendar,
            final List<JobDto> jobs, int at) {
        if (!isFor(owner)) {
            done();
            return;
        }
        Map<String, String> known = read();
        for (int iter = at; iter < jobs.size(); iter++) {
            final JobDto job = jobs.get(iter);
            if (isGone(job) || "COMPLETED".equals(job.status())) {
                continue;
            }
            String id = event(known.get(job.id()));
            final String now = job.title() + '\n' + job.siteName() + '\n' + job.address() + '\n' + job.customer()
                    + '\n' + job.description() + '\n' + job.plannedStart() + '\n' + job.plannedEnd();
            if (id != null && now.equals(WRITTEN.get(job.id()))) {
                continue;
            }
            ZoneId zone = ZoneId.systemDefault();
            CalendarEvent event = new CalendarEvent();
            event.setCalendarId(calendar);
            if (id != null) {
                event.setId(id);
            }
            event.setTitle(job.title() + " - " + job.siteName());
            event.setLocation(job.address());
            event.setDescription(job.customer() + "\n" + job.description());
            event.setStart(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedStart()), zone));
            event.setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedEnd()), zone));
            final int after = iter + 1;
            source.saveEvent(event, CalendarMutationScope.THIS_INSTANCE).onResult((saved, err) -> {
                if (err != null) {
                    Log.e(err);
                } else if (saved != null && saved.getId() != null && isFor(owner)) {
                    Map<String, String> events = read();
                    events.put(job.id(), saved.getId() + '\t' + calendar + '\t' + job.plannedEnd());
                    store(events);
                    WRITTEN.put(job.id(), now);
                }
                write(source, owner, calendar, jobs, after);
            });
            return;
        }
        clean(source, owner, jobs, new ArrayList<String>(known.keySet()));
    }

    /// Whether the technician does not go there: the job is somebody else's, on
    /// hold, cancelled or not planned.
    private static boolean isGone(JobDto job) {
        UserDto me = Session.user();
        return job.plannedStart() <= 0 || "CANCELLED".equals(job.status()) || Catalog.isHeld(job.status())
                || me != null && !job.techId().equals(me.techId());
    }

    /// Takes the events of jobs that are gone out of the calendar, one after the
    /// other. What is over stays in it, and is not kept track of any more.
    private static void clean(final CalendarSource source, final String owner, final List<JobDto> jobs,
            final List<String> left) {
        if (left.isEmpty() || !isFor(owner)) {
            done();
            return;
        }
        final String id = left.remove(left.size() - 1);
        final String kept = read().get(id);
        final Runnable more = () -> clean(source, owner, jobs, left);
        final String[] parts = parts(kept);
        if (parts == null) {
            // Of a version that did not keep the calendar. The next change adds it.
            more.run();
            return;
        }
        if (Long.parseLong(parts[2]) < System.currentTimeMillis() - 86400000L) {
            forget(id);
            more.run();
            return;
        }
        Runnable delete = () -> {
            if (!isFor(owner)) {
                more.run();
                return;
            }
            source.deleteEvent(parts[1], parts[0], CalendarMutationScope.THIS_INSTANCE, null).onResult((ok, err) -> {
                boolean missing = err instanceof CalendarException
                        && ((CalendarException) err).getError() == CalendarError.NOT_FOUND;
                if (err != null && !missing) {
                    Log.e(err);
                } else if (isFor(owner)) {
                    forget(id);
                }
                more.run();
            });
        };
        for (JobDto job : jobs) {
            if (job.id().equals(id)) {
                (isGone(job) ? delete : more).run();
                return;
            }
        }
        FieldWork.job(id, job -> (isGone(job) ? delete : more).run(),
                (status, message) -> (status == 403 || status == 404 ? delete : more).run());
    }

    private static void forget(String job) {
        Map<String, String> events = read();
        events.remove(job);
        store(events);
        WRITTEN.remove(job);
    }

    /// The event, its calendar and when it ends, or null.
    private static String[] parts(String kept) {
        int first = kept == null ? -1 : kept.indexOf('\t');
        int second = first < 0 ? -1 : kept.indexOf('\t', first + 1);
        return second < 0 ? null : new String[] {kept.substring(0, first), kept.substring(first + 1, second),
            kept.substring(second + 1)};
    }

    private static String event(String kept) {
        String[] parts = parts(kept);
        return parts == null ? kept : parts[0];
    }

    private static Map<String, String> read() {
        Map<String, String> out = new HashMap<String, String>();
        String lines = Prefs.calendarEvents();
        if (lines == null) {
            return out;
        }
        int at = 0;
        while (at < lines.length()) {
            int end = lines.indexOf('\n', at);
            if (end < 0) {
                end = lines.length();
            }
            String line = lines.substring(at, end);
            int eq = line.indexOf('=');
            if (eq > 0) {
                out.put(line.substring(0, eq), line.substring(eq + 1));
            }
            at = end + 1;
        }
        return out;
    }

    private static void store(Map<String, String> events) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : events.entrySet()) {
            out.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        Prefs.setCalendarEvents(out.toString());
    }
}
