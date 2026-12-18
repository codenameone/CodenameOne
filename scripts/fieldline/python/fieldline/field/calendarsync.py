"""Puts a technician's planned jobs into the phone's own calendar.

Write-only access is all it asks for: the app never reads the calendar. The
event made for each job is remembered on this device as ``jobId=eventId``, so
a job the planner moved updates its event in place instead of adding a second
one.
"""
from java.com.codename1.calendar import (CalendarAccess, CalendarAuthorizationStatus, CalendarDateTime,
                                         CalendarEvent, CalendarMutationScope, LocalCalendarSource)
from java.com.codename1.io import Log
from java.java.time import Instant, ZoneId

from fieldline import prefs
from fieldline.ui import ui


class _State:
    asked = False


_s = _State()


def request():
    """The switch in Settings was turned on: ask the platform for access now,
    while the user is looking at why."""
    source = LocalCalendarSource.getInstance()
    if not source.isAvailable():
        ui.say("This device has no calendar the app can write to")
        prefs.setCalendarSync(False)
        return
    _s.asked = True

    def answered(status, err):
        if err is not None or status == CalendarAuthorizationStatus.DENIED \
                or status == CalendarAuthorizationStatus.RESTRICTED:
            prefs.setCalendarSync(False)
            ui.say("Calendar access was not allowed")

    source.requestAuthorization(CalendarAccess.EVENTS_WRITE_ONLY).onResult(answered)


def sync(jobs):
    """Writes or updates an event for each of ``jobs`` that is planned."""
    if not prefs.calendarSync() or jobs is None or jobs.isEmpty():
        return
    source = LocalCalendarSource.getInstance()
    if not source.isAvailable():
        return
    if not _s.asked:
        _s.asked = True

        def answered(status, err):
            if err is None and (status == CalendarAuthorizationStatus.WRITE_ONLY
                                or status == CalendarAuthorizationStatus.FULL):
                _write(source, jobs)

        source.requestAuthorization(CalendarAccess.EVENTS_WRITE_ONLY).onResult(answered)
        return
    _write(source, jobs)


def _write(source, jobs):
    known = _read()
    zone = ZoneId.systemDefault()
    for job in jobs:
        if job.plannedStart() <= 0 or job.status() == "COMPLETED":
            continue
        event = CalendarEvent()
        eventId = known.get(job.id())
        if eventId is not None:
            event.setId(eventId)
        event.setTitle(job.title() + " - " + job.siteName())
        event.setLocation(job.address())
        event.setDescription(job.customer() + "\n" + job.description())
        event.setStart(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedStart()), zone))
        event.setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedEnd()), zone))

        def saved(made, err, jobId=job.id()):
            if err is not None:
                Log.e(err)
                return
            if made is not None and made.getId() is not None:
                now = _read()
                now[jobId] = made.getId()
                _store(now)

        source.saveEvent(event, CalendarMutationScope.THIS_INSTANCE).onResult(saved)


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
