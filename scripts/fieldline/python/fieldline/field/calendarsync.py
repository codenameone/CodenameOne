"""Puts a technician's planned jobs into the phone's own calendar.

The event made for each job is remembered on this device as ``jobId=eventId``,
so a job the planner moved updates its event in place instead of adding a second
one.
"""
from java.com.codename1.calendar import (CalendarAccess, CalendarAuthorizationStatus, CalendarDateTime,
                                         CalendarEvent, CalendarInfo, CalendarMutationScope, LocalCalendarSource)
from java.com.codename1.io import Log
from java.java.time import Instant, ZoneId

from fieldline import prefs
from fieldline.ui import ui


class _State:
    asked = False
    allowed = False
    # Whether events are being written, and the jobs to go on with after them.
    busy = False
    next = None
    # What each event was written from, by job: a day is shown far more often
    # than it changes.
    written = {}


_s = _State()


def request():
    """The switch in Settings was turned on: ask the platform for access now,
    while the user is looking at why."""
    source = LocalCalendarSource.getInstance()
    if not source.isAvailable():
        ui.say("This device has no calendar the app can write to")
        prefs.setCalendarSync(False)
        return

    def refused():
        prefs.setCalendarSync(False)
        ui.say("Calendar access was not allowed")

    _ask(source, lambda: None, refused)


def _ask(source, yes, no):
    """Full access: with less, a phone neither says which calendars there are
    nor finds an event again to change it."""
    _s.asked = True

    def answered(status, err):
        _s.allowed = err is None and status == CalendarAuthorizationStatus.FULL
        if _s.allowed:
            yes()
        else:
            no()

    source.requestAuthorization(CalendarAccess.EVENTS_FULL).onResult(answered)


def sync(jobs):
    """Writes or updates an event for each of ``jobs`` that is planned."""
    if not prefs.calendarSync() or jobs is None or jobs.isEmpty():
        return
    source = LocalCalendarSource.getInstance()
    if not source.isAvailable():
        return
    if not _s.asked:
        _ask(source, lambda: sync(jobs), lambda: None)
        return
    if not _s.allowed:
        return
    if _s.busy:
        # Or two of them would each add an event for the same new job.
        _s.next = jobs
        return
    _s.busy = True

    def listed(page, err):
        calendar = _choose(page) if err is None else None
        if calendar is None:
            if err is not None:
                Log.e(err)
            _done()
        else:
            _write(source, calendar, jobs, 0)

    source.listCalendars(CalendarInfo.ContentType.EVENTS, None).onResult(listed)


def _choose(page):
    """The user's main calendar, or else the first that can be written to."""
    out = None
    for info in page.getItems():
        if not info.isReadOnly() and (out is None or info.isPrimary()):
            out = info.getId()
    return out


def _done():
    _s.busy = False
    more = _s.next
    _s.next = None
    if more is not None:
        sync(more)


def _write(source, calendar, jobs, at):
    """One after the other, from ``at`` on."""
    known = _read()
    zone = ZoneId.systemDefault()
    for i in range(at, jobs.size()):
        job = jobs.get(i)
        if job.plannedStart() <= 0 or job.status() == "COMPLETED":
            continue
        eventId = known.get(job.id())
        now = "\n".join([str(job.title()), str(job.siteName()), str(job.address()), str(job.customer()),
                         str(job.description()), str(job.plannedStart()), str(job.plannedEnd())])
        if eventId is not None and _s.written.get(job.id()) == now:
            continue
        event = CalendarEvent()
        event.setCalendarId(calendar)
        if eventId is not None:
            event.setId(eventId)
        event.setTitle(job.title() + " - " + job.siteName())
        event.setLocation(job.address())
        event.setDescription(job.customer() + "\n" + job.description())
        event.setStart(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedStart()), zone))
        event.setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedEnd()), zone))

        def saved(made, err, jobId=job.id(), now=now, after=i + 1):
            if err is not None:
                Log.e(err)
            elif made is not None and made.getId() is not None:
                events = _read()
                events[jobId] = made.getId()
                _store(events)
                _s.written[jobId] = now
            _write(source, calendar, jobs, after)

        source.saveEvent(event, CalendarMutationScope.THIS_INSTANCE).onResult(saved)
        return
    _done()


def _read():
    out = {}
    lines = prefs.calendarEvents()
    if lines is None:
        return out
    for line in lines.split("\n"):
        eq = line.find("=")
        if eq > 0:
            out[line[:eq]] = line[eq + 1:]
    return out


def _store(events):
    prefs.setCalendarEvents("".join(k + "=" + v + "\n" for k, v in events.items()))
