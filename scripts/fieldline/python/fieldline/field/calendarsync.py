"""Puts a technician's planned jobs into the phone's own calendar.

The event made for each job is remembered on this device as ``jobId=eventId``,
with the calendar and the end of each, so a job the planner moved, to another day
as well, updates its event in place instead of adding a second one. The events go
when the account is closed or somebody else signs in.
"""
from java.com.codename1.calendar import (CalendarAccess, CalendarAuthorizationStatus, CalendarDateTime,
                                         CalendarError, CalendarEvent, CalendarException, CalendarInfo,
                                         CalendarMutationScope, LocalCalendarSource)
from java.com.codename1.io import Log
from java.com.codenameone.examples.fieldline.domain import Catalog
from java.java.lang import System
from java.java.time import Instant, ZoneId

from fieldline import prefs
from fieldline.field import answers
from fieldline.net import api, session
from fieldline.ui import ui

_DAY = 86400000
# The day is shown at every news of it. Its jobs come along, those of other days
# are a request each.
_LOOK_AGAIN = 10 * 60000


class _State:
    asked = False
    # Whether the user is looking at the question just now.
    asking = False
    allowed = False
    # What is being written, or None, and the jobs to go on with after it.
    current = None
    next = None
    # What each event was written from, by job: a day is shown far more often
    # than it changes.
    written = {}
    # When each job of another day was asked about last.
    looked = {}


_s = _State()


class _Run:
    """One round through the calendar, for the session it began in."""

    def __init__(self, source, jobs):
        self.source = source
        self.jobs = [jobs.get(i) for i in range(jobs.size())]
        self.owner = session.owner()
        self.session = session.number()
        self.calendar = None

    def isSignedIn(self):
        return (self is _s.current and self.owner is not None and self.session == session.number()
                and self.owner == session.owner())

    def isOn(self):
        """Whether it goes on: the switch is on as well."""
        return self.isSignedIn() and prefs.calendarSync()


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
    _s.asking = True

    def answered(status, err):
        _s.asking = False
        _s.allowed = err is None and status == CalendarAuthorizationStatus.FULL
        # The day may have changed while the question was up.
        newer = _s.next
        _s.next = None
        if _s.allowed:
            yes()
        else:
            no()
        if newer is not None:
            sync(newer)

    source.requestAuthorization(CalendarAccess.EVENTS_FULL).onResult(answered)


def sync(jobs):
    """Writes or updates an event for each of ``jobs`` that is planned, and
    takes out those of jobs that are gone: also when no job is left."""
    if not prefs.calendarSync() or jobs is None:
        return
    source = LocalCalendarSource.getInstance()
    if not source.isAvailable():
        return
    if not _s.asked:
        if jobs.isEmpty() and not _read():
            return
        _ask(source, lambda: sync(jobs), lambda: None)
        return
    if _s.asking or _s.current is not None and _s.current.isSignedIn():
        # Two at once would each add an event for the same new job.
        _s.next = jobs
        return
    if not _s.allowed:
        return
    resume()
    _s.next = None
    run = _Run(source, jobs)
    _s.current = run

    def listed(page, err):
        run.calendar = _choose(page) if err is None else None
        if run.calendar is None:
            if err is not None:
                Log.e(err)
            _done(run)
        else:
            _write(run, 0)

    source.listCalendars(CalendarInfo.ContentType.EVENTS, None).onResult(listed)


def clear():
    """Takes every event out again: the account they are of is closed, or
    somebody else signed in. They have customers' names and addresses in them."""
    _s.current = None
    _s.next = None
    _s.written.clear()
    _s.looked.clear()
    # Noted first: a calendar that cannot be reached now is asked again.
    _leave(list(_read().values()) + _lines(prefs.calendarPast()))
    prefs.setCalendarEvents("")
    prefs.setCalendarPast("")
    resume()


def resume():
    """Takes out the events that were to go and are still there."""
    left = _lines(prefs.calendarLeft())
    source = LocalCalendarSource.getInstance()
    if not left or not source.isAvailable():
        return
    for kept in left:
        _takeOut(source, kept)


def _takeOut(source, kept):
    def deleted(ok, err):
        if err is not None and not _isMissing(err):
            Log.e(err)
            return
        prefs.setCalendarLeft(_joined([line for line in _lines(prefs.calendarLeft()) if line != kept]))

    parts = _parts(kept)
    source.deleteEvent(None if parts is None else parts[1], _event(kept), CalendarMutationScope.THIS_INSTANCE,
                       None).onResult(deleted)


def _leave(events):
    """Notes events that are to go."""
    left = _lines(prefs.calendarLeft())
    for kept in events:
        if kept not in left:
            left.append(kept)
    prefs.setCalendarLeft(_joined(left))


def _lines(text):
    return [line for line in text.split("\n") if line]


def _joined(lines):
    return "".join(line + "\n" for line in lines)


def _choose(page):
    """The user's main calendar, or else one that can be written to. Of several
    the same one each time, in whatever order they come: events would move."""
    found = [(not info.isPrimary(), info.getId()) for info in page.getItems() if not info.isReadOnly()]
    return min(found)[1] if found else None


def _done(run):
    if run is not _s.current:
        return
    _s.current = None
    more = _s.next
    _s.next = None
    if more is not None:
        sync(more)


def _write(run, at):
    """One after the other, from ``at`` on."""
    if not run.isOn():
        _done(run)
    elif at == len(run.jobs):
        _clean(run, list(_read()))
    else:
        job = run.jobs[at]

        def more():
            _write(run, at + 1)

        if _isGone(job) or job.status() == "COMPLETED":
            more()
        else:
            _save(run, job, more)


def _save(run, job, then):
    """Writes the event of one job, if anything in it changed."""
    jobId = job.id()
    eventId = _event(_read().get(jobId))
    now = "\n".join([str(job.title()), str(job.siteName()), str(job.address()), str(job.customer()),
                     str(job.description()), str(job.plannedStart()), str(job.plannedEnd())])
    if eventId is not None and _s.written.get(jobId) == now:
        then()
        return
    zone = ZoneId.systemDefault()
    event = CalendarEvent()
    event.setCalendarId(run.calendar)
    if eventId is not None:
        event.setId(eventId)
    event.setTitle(job.title() + " - " + job.siteName())
    event.setLocation(job.address())
    event.setDescription(job.customer() + "\n" + job.description())
    event.setStart(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedStart()), zone))
    event.setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(job.plannedEnd()), zone))

    def saved(made, err):
        if err is not None:
            if eventId is not None and _isMissing(err) and run.isOn():
                # The user deleted it: the job gets another.
                _forget(jobId)
                _save(run, job, then)
                return
            Log.e(err)
        elif made is not None and made.getId() is not None:
            kept = made.getId() + "\t" + run.calendar + "\t" + str(job.plannedEnd())
            if run.isSignedIn():
                events = _read()
                events[jobId] = kept
                _store(events)
                _s.written[jobId] = now
            elif not _isKept(made.getId()):
                # Nobody would know of it. Also when an event was changed: iOS
                # saves one that the user deleted as another.
                _leave([kept])
                resume()
        then()

    run.source.saveEvent(event, CalendarMutationScope.THIS_INSTANCE).onResult(saved)


def _isKept(eventId):
    """Whether the event is on record for the account the calendar's events are
    of, which finds it there when it signs in again."""
    return any(_event(kept) == eventId for kept in list(_read().values()) + _lines(prefs.calendarPast()))


def _isMissing(err):
    return isinstance(err, CalendarException) and err.getError() == CalendarError.NOT_FOUND


def _isGone(job):
    """Whether the technician does not go there: the job is somebody else's, on
    hold, cancelled or not planned."""
    me = session.user()
    return (job.plannedStart() <= 0 or job.status() == "CANCELLED" or Catalog.isHeld(job.status())
            or me is not None and job.techId() != me.techId())


def _isOver(end):
    return end < System.currentTimeMillis() - _DAY


def _clean(run, left):
    """Looks after the events of jobs that are not on this day, one after the
    other: one that is gone is taken out of the calendar, and one that moved to
    another day is moved. What is over stays in it, and is only kept track of
    for ``clear``."""
    if not left or not run.isOn():
        _done(run)
        return
    jobId = left.pop()

    def more():
        _clean(run, left)

    kept = _read().get(jobId)
    parts = _parts(kept)
    # One of a version that did not keep the calendar does not say when it ends.
    over = parts is not None and _isOver(int(parts[2]))

    def gone():
        if not run.isOn():
            more()
        elif over:
            _past(jobId)
            more()
        else:
            _delete(run, jobId, None if parts is None else parts[1], _event(kept), more)

    for job in run.jobs:
        if job.id() == jobId:
            # It is asked about as soon as it leaves this day.
            _s.looked.pop(jobId, None)
            if _isGone(job):
                gone()
            else:
                more()
            return

    def found(job):
        _s.looked[jobId] = System.currentTimeMillis()
        if _isGone(job):
            gone()
        elif not run.isOn():
            more()
        elif job.status() == "COMPLETED" or _isOver(job.plannedEnd()):
            if over or parts is None and _isOver(job.plannedEnd()):
                _past(jobId)
            more()
        else:
            _save(run, job, more)

    def failed(status, message):
        if status in (403, 404):
            gone()
        else:
            more()

    seen = _s.looked.get(jobId)
    if seen is not None and System.currentTimeMillis() - seen < _LOOK_AGAIN:
        more()
        return
    api.field().job(jobId, answers.job(found, failed))


def _delete(run, jobId, calendar, event, then):
    def deleted(ok, err):
        if err is not None and not _isMissing(err):
            Log.e(err)
        elif run.isSignedIn():
            _forget(jobId)
        then()

    run.source.deleteEvent(calendar, event, CalendarMutationScope.THIS_INSTANCE, None).onResult(deleted)


def _past(jobId):
    over = _lines(prefs.calendarPast())
    kept = _read().get(jobId)
    if kept is not None and kept not in over:
        prefs.setCalendarPast(_joined(over + [kept]))
    _forget(jobId)


def _forget(jobId):
    events = _read()
    events.pop(jobId, None)
    _store(events)
    _s.written.pop(jobId, None)
    _s.looked.pop(jobId, None)


def _parts(kept):
    """The event, its calendar and when it ends, or None."""
    parts = kept.split("\t") if kept else []
    return parts if len(parts) == 3 else None


def _event(kept):
    parts = _parts(kept)
    return kept if parts is None else parts[0]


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
