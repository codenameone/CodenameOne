"""The phone's own calendar: what is busy on it, and the entries this app adds.

Two uses, one place that knows about permissions. A client can ask for the
times that clash with their calendar to be marked, and a booked appointment
can be added to it with a reminder. A provider's busy times are read the same
way and sent to the server, never their titles or guests."""
from java.com.codename1.calendar import (CalendarAccess, CalendarAlarm, CalendarAuthorizationStatus,
                                         CalendarCapability, CalendarDateTime, CalendarEvent, CalendarInfo,
                                         CalendarMutationScope, LocalCalendarSource)
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.java.time import Duration, Instant, ZoneId

_EVENT_PREFIX = "slate.event."
_INDEX = "slate.events"


def _source():
    return LocalCalendarSource.getInstance()


def _supports(capability):
    s = _source()
    return s is not None and s.isAvailable() and s.getCapabilities().supports(capability)


def canReadBusy():
    """Whether the phone's calendar can say when it is busy."""
    return _supports(CalendarCapability.FREE_BUSY)


def canWrite():
    """Whether an appointment can be added to the phone's calendar."""
    return _supports(CalendarCapability.WRITE_EVENTS)


def canListen():
    """Whether the phone says when its calendar changes."""
    return _supports(CalendarCapability.LOCAL_CHANGE_LISTENER)


def authorize(access, done):
    """Makes sure the app may use the calendar for ``access``, asking once if
    it never has. ``done(granted)`` is told on the EDT."""
    s = _source()
    if s is None or not s.isAvailable():
        done(False)
        return
    now = s.getAuthorizationStatus(access)
    if _granted(now, access):
        done(True)
        return
    if now != CalendarAuthorizationStatus.NOT_DETERMINED:
        done(False)
        return
    s.requestAuthorization(access).ready(
        lambda status: _later(lambda: done(_granted(status, access)))).except_(
        lambda failed: _later(lambda: done(False)))


def _granted(status, access):
    if status == CalendarAuthorizationStatus.FULL:
        return True
    return status == CalendarAuthorizationStatus.WRITE_ONLY and access == CalendarAccess.EVENTS_WRITE_ONLY


def calendars(done):
    """The calendars on the phone, or none when it may not read them."""
    def authorized(ok):
        if not ok:
            done([])
            return
        _source().listCalendars(CalendarInfo.ContentType.EVENTS, None).ready(
            lambda page: _later(lambda: done(_items(page)))).except_(
            lambda failed: _later(lambda: done([])))

    authorize(CalendarAccess.EVENTS_READ_ONLY, authorized)


def _items(page):
    out = []
    if page is not None and page.getItems() is not None:
        for c in page.getItems():
            out.append(c)
    return out


def busy(ids, start, end, done):
    """The spans between ``start`` and ``end`` (milliseconds) the calendars
    ``ids`` say are busy, as (from, to) pairs; every calendar when ``ids`` is
    None or empty."""
    def authorized(ok):
        if not ok:
            done([])
            return
        if ids is not None and len(ids) > 0:
            _query(ids, start, end, done)
            return
        calendars(lambda everything: _query([c.getId() for c in everything], start, end, done))

    authorize(CalendarAccess.EVENTS_READ_ONLY, authorized)


def _query(ids, start, end, done):
    if len(ids) == 0:
        done([])
        return
    _source().queryFreeBusy(ids, Instant.ofEpochMilli(start), Instant.ofEpochMilli(end)).ready(
        lambda found: _later(lambda: done(_spans(found)))).except_(
        lambda failed: _later(lambda: done([])))


def _spans(found):
    out = []
    for i in (found or []):
        if i.getAvailability() == CalendarEvent.Availability.FREE:
            continue
        out.append((i.getStartTime().toEpochMilli(), i.getEndTime().toEpochMilli()))
    return out


def clashes(busySpans, start, end):
    """Whether any of ``busySpans`` overlaps the time from ``start`` to ``end``."""
    for b in busySpans:
        if b[0] < end and start < b[1]:
            return True
    return False


def save(a, title, alarmMinutes, done):
    """Adds the appointment ``a`` to the calendar, or moves the entry already
    there, with a reminder ``alarmMinutes`` ahead. ``done(ok)`` is told on the
    EDT."""
    def authorized(ok):
        if not ok:
            done(False)
            return
        zone = ZoneId.systemDefault()
        event = (CalendarEvent()
                 .setTitle(title)
                 .setLocation(a.meetingUrl() if a.online() else a.locationName())
                 .setDescription("" if a.icsUrl() is None else a.icsUrl())
                 .setStart(CalendarDateTime.instant(Instant.ofEpochMilli(a.start()), zone))
                 .setEnd(CalendarDateTime.instant(Instant.ofEpochMilli(a.end()), zone))
                 .setAvailability(CalendarEvent.Availability.BUSY)
                 .putProviderData("slate.appointment", a.id()))
        known = _eventOf(a.id())
        bar = known.find("|")
        if bar >= 0:
            event.setCalendarId(known[:bar] if bar > 0 else None)
            event.setId(known[bar + 1:])
        if alarmMinutes > 0 and _source().getCapabilities().supports(CalendarCapability.ALARMS):
            event.addAlarm(CalendarAlarm().setTimeBefore(Duration.ofMinutes(alarmMinutes)))

        def saved(entry):
            if entry is not None and entry.getId() is not None:
                calendar = "" if entry.getCalendarId() is None else entry.getCalendarId()
                Preferences.set(_EVENT_PREFIX + a.id(), calendar + "|" + entry.getId())
                _index(a.id(), True)
            done(True)

        _source().saveEvent(event, CalendarMutationScope.THIS_INSTANCE).ready(
            lambda entry: _later(lambda: saved(entry))).except_(
            lambda failed: _later(lambda: done(False)))

    authorize(CalendarAccess.EVENTS_WRITE_ONLY, authorized)


def added(id):
    """Whether this app added the appointment to the calendar."""
    return len(_eventOf(id)) > 0


def remove(id):
    """Takes the appointment's entry out of the calendar and forgets it."""
    known = _eventOf(id)
    if len(known) == 0:
        return
    Preferences.delete(_EVENT_PREFIX + id)
    _index(id, False)
    s = _source()
    if s is None or not s.isAvailable():
        return
    bar = known.find("|")
    calendar = known[:bar] if bar > 0 else None
    s.deleteEvent(calendar, known[bar + 1:], CalendarMutationScope.THIS_INSTANCE, None)


def owned():
    """The appointments this app has an entry for."""
    return [p for p in Preferences.get(_INDEX, "").split(",") if len(p) > 0]


def removeAll():
    """Takes every entry this app added out of the calendar."""
    for id in owned():
        remove(id)
    Preferences.delete(_INDEX)


def _index(id, add):
    ids = [i for i in owned() if i != id]
    if add:
        ids.append(id)
    Preferences.set(_INDEX, ",".join(ids))


def _eventOf(id):
    return Preferences.get(_EVENT_PREFIX + id, "")


def _later(r):
    CN.callSerially(r)
