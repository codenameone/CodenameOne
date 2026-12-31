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
import com.codename1.io.Util;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Puts a technician's planned jobs into the phone's own calendar.
///
/// The event made for each job is remembered on this device as
/// `jobId=eventId`, with the calendar and the end of each, so a job the planner
/// moved, to another day as well, updates its event in place instead of adding a
/// second one. The events go when the account is closed or somebody else signs in.
public final class CalendarSync {
    private static boolean asked;
    /// Whether the user is looking at the question just now.
    private static boolean asking;
    private static boolean allowed;
    /// What is being written, or null, and the jobs to go on with after it.
    private static Run current;
    private static List<JobDto> next;
    /// What each event was written from, by job: a day is shown far more often than
    /// it changes.
    private static final Map<String, String> WRITTEN = new HashMap<String, String>();

    private CalendarSync() {
    }

    /// One round through the calendar, for the session it began in.
    private static final class Run {
        private final CalendarSource source;
        private final List<JobDto> jobs;
        private final String owner = Session.owner();
        private final int session = Session.number();
        private String calendar;

        Run(CalendarSource source, List<JobDto> jobs) {
            this.source = source;
            this.jobs = jobs;
        }

        boolean isSignedIn() {
            return this == current && owner != null && session == Session.number() && owner.equals(Session.owner());
        }

        /// Whether it goes on: the switch is on as well.
        boolean isOn() {
            return isSignedIn() && Prefs.calendarSync();
        }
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
        asking = true;
        source.requestAuthorization(CalendarAccess.EVENTS_FULL).onResult((status, err) -> {
            asking = false;
            allowed = err == null && status == CalendarAuthorizationStatus.FULL; // NOPMD LateCallback - one question at a time, see asking
            // The day may have changed while the question was up.
            List<JobDto> newer = next;
            next = null; // NOPMD LateCallback - one question at a time, see asking
            (allowed ? yes : no).run();
            if (newer != null) {
                sync(newer);
            }
        });
    }

    /// Writes or updates an event for each of `jobs` that is planned, and takes
    /// out those of jobs that are gone: also when no job is left.
    public static void sync(final List<JobDto> jobs) {
        if (!Prefs.calendarSync() || jobs == null) {
            return;
        }
        final CalendarSource source = LocalCalendarSource.getInstance();
        if (!source.isAvailable()) {
            return;
        }
        if (!asked) {
            if (jobs.isEmpty() && read().isEmpty()) {
                return;
            }
            ask(source, () -> sync(jobs), () -> { });
            return;
        }
        if (asking || current != null && current.isSignedIn()) {
            // Two at once would each add an event for the same new job.
            next = jobs;
            return;
        }
        if (!allowed) {
            return;
        }
        resume();
        next = null;
        final Run run = new Run(source, jobs);
        current = run;
        source.listCalendars(CalendarInfo.ContentType.EVENTS, null).onResult((page, err) -> {
            run.calendar = err == null ? choose(page) : null;
            if (run.calendar == null) {
                if (err != null) {
                    Log.e(err);
                }
                done(run);
            } else {
                write(run, 0);
            }
        });
    }

    /// Takes every event out again: the account they are of is closed, or somebody
    /// else signed in. They have customers' names and addresses in them.
    public static void clear() {
        current = null;
        next = null;
        WRITTEN.clear();
        Set<String> left = lines(Prefs.calendarLeft());
        left.addAll(read().values());
        left.addAll(lines(Prefs.calendarPast()));
        // Noted first: a calendar that cannot be reached now is asked again.
        Prefs.setCalendarLeft(join(left));
        Prefs.setCalendarEvents("");
        Prefs.setCalendarPast("");
        resume();
    }

    /// Takes out the events that were to go and are still there.
    public static void resume() {
        Set<String> left = lines(Prefs.calendarLeft());
        CalendarSource source = LocalCalendarSource.getInstance();
        if (left.isEmpty() || !source.isAvailable()) {
            return;
        }
        for (final String kept : left) {
            String[] parts = parts(kept);
            source.deleteEvent(parts == null ? null : parts[1], event(kept), CalendarMutationScope.THIS_INSTANCE, null)
                    .onResult((ok, err) -> {
                        if (err != null && !isMissing(err)) {
                            Log.e(err);
                            return;
                        }
                        Set<String> now = lines(Prefs.calendarLeft());
                        if (now.remove(kept)) {
                            Prefs.setCalendarLeft(join(now));
                        }
                    });
        }
    }

    private static Set<String> lines(String text) {
        Set<String> out = new LinkedHashSet<String>();
        for (String line : Util.split(text, "\n")) {
            if (line.length() > 0) {
                out.add(line);
            }
        }
        return out;
    }

    private static String join(Set<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(line).append('\n');
        }
        return out.toString();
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

    private static void done(Run run) {
        if (run != current) {
            return;
        }
        current = null;
        List<JobDto> more = next;
        next = null;
        if (more != null) {
            sync(more);
        }
    }

    /// One after the other, from `at` on.
    private static void write(Run run, int at) {
        if (!run.isOn()) {
            done(run);
        } else if (at == run.jobs.size()) {
            clean(run, new ArrayList<String>(read().keySet()));
        } else {
            JobDto job = run.jobs.get(at);
            Runnable more = () -> write(run, at + 1);
            if (isGone(job) || "COMPLETED".equals(job.status())) {
                more.run();
            } else {
                save(run, job, more);
            }
        }
    }

    /// Writes the event of one job, if anything in it changed.
    private static void save(final Run run, final JobDto job, final Runnable then) {
        final String id = event(read().get(job.id()));
        final String now = job.title() + '\n' + job.siteName() + '\n' + job.address() + '\n' + job.customer()
                + '\n' + job.description() + '\n' + job.plannedStart() + '\n' + job.plannedEnd();
        if (id != null && now.equals(WRITTEN.get(job.id()))) {
            then.run();
            return;
        }
        ZoneId zone = ZoneId.systemDefault();
        CalendarEvent event = new CalendarEvent();
        event.setCalendarId(run.calendar);
        if (id != null) {
            event.setId(id);
        }
        event.setTitle(job.title() + " - " + job.siteName());
        event.setLocation(job.address());
        event.setDescription(job.customer() + "\n" + job.description());
        event.setStart(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedStart()), zone));
        event.setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedEnd()), zone));
        run.source.saveEvent(event, CalendarMutationScope.THIS_INSTANCE).onResult((saved, err) -> {
            if (err != null) {
                if (id != null && isMissing(err) && run.isOn()) {
                    // The user deleted it: the job gets another.
                    forget(job.id());
                    save(run, job, then);
                    return;
                }
                Log.e(err);
            } else if (saved != null && saved.getId() != null) {
                if (run.isSignedIn()) {
                    Map<String, String> events = read();
                    events.put(job.id(), saved.getId() + '\t' + run.calendar + '\t' + job.plannedEnd());
                    store(events);
                    WRITTEN.put(job.id(), now);
                } else if (!isKept(saved.getId())) {
                    // Nobody would know of it. Also when an event was changed: iOS
                    // saves one that the user deleted as another.
                    Set<String> left = lines(Prefs.calendarLeft());
                    left.add(saved.getId() + '\t' + run.calendar + '\t' + job.plannedEnd());
                    Prefs.setCalendarLeft(join(left));
                    resume();
                }
            }
            then.run();
        });
    }

    /// Whether the event is on record for the account the calendar's events are of,
    /// which finds it there when it signs in again.
    private static boolean isKept(String id) {
        Set<String> kept = lines(Prefs.calendarPast());
        kept.addAll(read().values());
        for (String each : kept) {
            if (id.equals(event(each))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMissing(Throwable err) {
        return err instanceof CalendarException && ((CalendarException) err).getError() == CalendarError.NOT_FOUND;
    }

    /// Whether the technician does not go there: the job is somebody else's, on
    /// hold, cancelled or not planned.
    private static boolean isGone(JobDto job) {
        UserDto me = Session.user();
        return job.plannedStart() <= 0 || "CANCELLED".equals(job.status()) || Catalog.isHeld(job.status())
                || me != null && !job.techId().equals(me.techId());
    }

    /// Looks after the events of jobs that are not on this day, one after the
    /// other: one that is gone is taken out of the calendar, and one that moved to
    /// another day is moved. What is over stays in it, and is only kept track of for
    /// [#clear()].
    private static void clean(final Run run, final List<String> left) {
        if (left.isEmpty() || !run.isOn()) {
            done(run);
            return;
        }
        final String id = left.remove(left.size() - 1);
        final Runnable more = () -> clean(run, left);
        final String kept = read().get(id);
        final String[] parts = parts(kept);
        // One of a version that did not keep the calendar does not say when it ends.
        final boolean over = parts != null && isOver(Long.parseLong(parts[2]));
        Runnable gone = () -> {
            if (!run.isOn()) {
                more.run();
            } else if (over) {
                past(id);
                more.run();
            } else {
                delete(run, id, parts == null ? null : parts[1], event(kept), more);
            }
        };
        for (JobDto job : run.jobs) {
            if (job.id().equals(id)) {
                (isGone(job) ? gone : more).run();
                return;
            }
        }
        FieldWork.job(id, job -> {
            if (isGone(job)) {
                gone.run();
            } else if (!run.isOn()) {
                more.run();
            } else if ("COMPLETED".equals(job.status()) || isOver(job.plannedEnd())) {
                if (over || parts == null && isOver(job.plannedEnd())) {
                    past(id);
                }
                more.run();
            } else {
                save(run, job, more);
            }
        }, (status, message) -> (status == 403 || status == 404 ? gone : more).run());
    }

    private static boolean isOver(long end) {
        return end < System.currentTimeMillis() - 86400000L;
    }

    private static void delete(Run run, String id, String calendar, String event, Runnable then) {
        run.source.deleteEvent(calendar, event, CalendarMutationScope.THIS_INSTANCE, null).onResult((ok, err) -> {
            if (err != null && !isMissing(err)) {
                Log.e(err);
            } else if (run.isSignedIn()) {
                forget(id);
            }
            then.run();
        });
    }

    private static void past(String job) {
        Set<String> over = lines(Prefs.calendarPast());
        over.add(read().get(job));
        Prefs.setCalendarPast(join(over));
        forget(job);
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
