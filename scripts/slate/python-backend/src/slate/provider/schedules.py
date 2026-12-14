# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.

"""``Schedules``: a provider's weekly hours and time off, and the schedules
the diary shows. A ``LocalDate`` is an epoch-day number."""
from sqlalchemy import delete, select

from slate import clock, ids, text, web, zones
from slate.booking import availability, bookings, states
from slate.catalog import catalog
from slate.domain import Appointment, BusyBlock, Location, Provider, TimeOff, WorkingHours
from slate.live import live_hub
from slate.web import Status

MAX_DAYS = 31
MAX_SHIFTS = 28
DAY = 86400000


# ------------------------------------------------------------------ hours

def week(s, username):
    _provider(s, username)
    rows = s.scalars(select(WorkingHours).where(WorkingHours.username == username)
                     .order_by(WorkingHours.weekday.asc(), WorkingHours.start_minute.asc(), WorkingHours.id.asc()))
    return {"hours": [{"id": w.id, "locationId": w.location_id, "weekday": w.weekday,
                       "startMinute": w.start_minute, "endMinute": w.end_minute} for w in rows]}


def save_week(s, username, ask):
    saved = _save_week(s, username, ask)
    s.commit()
    live_hub.schedule_changed(username)
    return saved


def _save_week(s, username, ask):
    _provider(s, username)
    if ask is None or ask.get("hours") is None:
        raise Status(400, "Nothing to save")
    items = ask["hours"]
    if not isinstance(items, list):
        raise Status(400, "hours is not a list")
    if len(items) > MAX_SHIFTS:
        raise Status(400, "That is more shifts than a week has room for")
    parsed = []
    for i, a in enumerate(items):
        if a is None:
            raise Status(400, "A shift is missing")
        if not isinstance(a, dict):
            raise Status(400, "A shift is not an object")
        weekday = web.number(a, "weekday")
        start = web.number(a, "startMinute")
        end = web.number(a, "endMinute")
        location = web.string(a, "locationId")
        catalog.range_(weekday, 1, 7, "The day")
        catalog.grid(start, 0, 1435, "A shift's start")
        catalog.grid(end, 5, 1440, "A shift's end")
        if end <= start:
            raise Status(400, "A shift has to end after it starts")
        catalog.open_location(s, location)
        for b in parsed:
            if b[0] == weekday and b[1] < end and start < b[2]:
                raise Status(400, "Two shifts on one day overlap")
        parsed.append((weekday, start, end, location))
    s.execute(delete(WorkingHours).where(WorkingHours.username == username))
    for weekday, start, end, location in parsed:
        s.add(WorkingHours(id=ids.next_id(), username=username, location_id=location, weekday=weekday,
                           start_minute=start, end_minute=end))
    s.flush()
    return week(s, username)


# --------------------------------------------------------------- time off

def time_off(s, username):
    now = clock.wall()
    rows = s.scalars(select(TimeOff).where(TimeOff.username == username)
                     .order_by(TimeOff.starts_at.asc(), TimeOff.id.asc()))
    return [_off_dto(t) for t in rows if t.ends_at > now]


def add_time_off(s, username, ask):
    added = _add_time_off(s, username, ask)
    s.commit()
    live_hub.schedule_changed(username)
    return added


def _add_time_off(s, username, ask):
    _provider(s, username)
    start = web.number(ask, "start")
    end = web.number(ask, "end")
    if ask is None or end <= start:
        raise Status(400, "Time off has to end after it starts")
    if end - start > 120 * DAY:
        raise Status(400, "Take up to four months off at a time")
    from slate.booking import queries
    clashes = 0
    for a in queries.for_provider(s, username, start, end):
        if a.state in (states.HELD, states.CONFIRMED):
            clashes += 1
    if clashes > 0:
        raise Status(409, "One booking falls in that time. Move or cancel it first" if clashes == 1
                     else "%d bookings fall in that time. Move or cancel them first" % clashes)
    row = TimeOff(id=ids.next_id(), username=username, starts_at=start, ends_at=end,
                  reason=text.optional(web.string(ask, "reason"), 120, "the reason"), created_at=clock.wall())
    s.add(row)
    s.flush()
    return _off_dto(row)


def remove_time_off(s, username, id_):
    removed = _remove_time_off(s, username, id_)
    s.commit()
    live_hub.schedule_changed(username)
    return removed


def _remove_time_off(s, username, id_):
    row = None
    if id_:
        row = s.scalar(select(TimeOff).where(TimeOff.id == id_, TimeOff.username == username))
    if row is None:
        raise Status(404, "No such time off")
    out = _off_dto(row)
    s.delete(row)
    s.flush()
    return out


# -------------------------------------------------------------- schedules

def schedule_of(s, username, from_, days):
    p = _provider(s, username)
    span = max(1, min(MAX_DAYS, days))
    zone = _zone_of(s, p.default_location)
    first = zones.local(zone, from_)[0]
    last = zones.local(zone, from_ + span * DAY - 1)[0]
    touched = last - first + 1
    return _schedule(s, p, first, min(MAX_DAYS + 1, touched), zone)


def day(s, day_text):
    return days(s, day_text, 1)


def days(s, day_text, count):
    first = availability.parse_day(day_text)
    span = max(1, min(MAX_DAYS, count))
    out = []
    for p in s.scalars(select(Provider).where(Provider.active == 1).order_by(Provider.display_name.asc(),
                                                                            Provider.username.asc())):
        out.append(_schedule(s, p, first, span, _zone_of(s, p.default_location)))
    return out


def _schedule(s, p, first, span, zone):
    from slate.booking import queries
    start = zones.at(first, 0, zone)
    end = zones.at(first + span, 0, zone)
    shifts = []
    rows = list(s.scalars(select(WorkingHours).where(WorkingHours.username == p.username)
                          .order_by(WorkingHours.weekday.asc(), WorkingHours.start_minute.asc(),
                                    WorkingHours.id.asc())))
    for d in range(span):
        one = first + d
        weekday = zones.weekday(one)
        for w in rows:
            if w.weekday == weekday:
                there = _zone_of(s, w.location_id)
                shifts.append({"start": zones.at(one, w.start_minute, there),
                               "end": zones.at(one, w.end_minute, there), "locationId": w.location_id})
    shown = [a for a in queries.for_provider(s, p.username, start, end) if a.state != states.CANCELLED]
    booked = bookings.dtos(s, shown)
    blocked = []
    for t in s.scalars(select(TimeOff).where(TimeOff.username == p.username, TimeOff.starts_at < end,
                                             TimeOff.ends_at > start).order_by(TimeOff.id)):
        blocked.append({"start": t.starts_at, "end": t.ends_at, "kind": "TIME_OFF", "label": t.reason,
                        "ref": t.id})
    for b in s.scalars(select(BusyBlock).where(BusyBlock.username == p.username, BusyBlock.starts_at < end,
                                               BusyBlock.ends_at > start).order_by(BusyBlock.id)):
        # A calendar says busy and nothing more: Slate never reads what the
        # provider's other appointments are.
        blocked.append({"start": b.starts_at, "end": b.ends_at, "kind": "CALENDAR", "label": "Busy",
                        "ref": b.link_id})
    return {"username": p.username, "displayName": p.display_name, "color": p.color, "from": start, "to": end,
            "shifts": shifts, "appointments": booked, "busy": blocked}


def _provider(s, username):
    p = s.get(Provider, username) if username else None
    if p is None:
        raise Status(404, "No such provider")
    return p


def _zone_of(s, location_id):
    loc = s.get(Location, location_id) if location_id else None
    return catalog.zone_of_business(s) if loc is None else zones.zone_of(loc.time_zone)


def _off_dto(t):
    return {"id": t.id, "start": t.starts_at, "end": t.ends_at, "reason": t.reason}
