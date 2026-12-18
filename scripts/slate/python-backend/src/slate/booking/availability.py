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

"""``Availability``: what a day offers, built from the database for the
slot engine, and the answers made from what the engine says."""
from sqlalchemy import select

from slate import clock, web, zones
from slate.booking import queries, slot_engine, states
from slate.catalog import catalog
from slate.domain import (AppointmentParty, Business, BusyBlock, GroupSlot, Location, Provider, Resource, TimeOff,
                          TravelTime, WorkingHours)
from slate.web import Status

MARGIN = 86400000


def day_slots(s, client, service_id, location_id, day_text, providers_csv):
    business = catalog.main(s)
    service = catalog.offered(s, service_id)
    location = catalog.open_location(s, location_id)
    day = parse_day(day_text)
    required = csv(providers_csv)
    candidates = candidates_of(s, service, required)
    request = build_request(s, business, service, location, day, candidates, required, client, clock.wall(), None)
    result = slot_engine.evaluate(request)
    empty = ""
    if len(result.slots) == 0:
        if len(candidates) == 0:
            empty = slot_engine.NOT_ENOUGH_PROVIDERS
        elif len(request.starts) == 0:
            empty = slot_engine.OUTSIDE_HOURS
        else:
            empty = _most_common(result)
    return {"day": zones.day_text(day), "timeZone": location.time_zone,
            "slots": slots(result.slots, candidates), "emptyReason": empty}


def find(s, client, ask):
    names = web.strings(ask, "providers") if ask is not None else None
    if names is None or len(names) == 0:
        raise Status(400, "Name who has to be there")
    business = catalog.main(s)
    service = catalog.offered(s, web.string(ask, "serviceId"))
    location = catalog.open_location(s, web.string(ask, "locationId"))
    start = parse_day(web.string(ask, "fromDay"))
    days = max(1, min(14, web.number(ask, "days")))
    candidates = candidates_of(s, service, names)
    for one in names:
        if not _contains(candidates, one):
            raise Status(409, "%s does not offer %s" % (one, service.name))
    out = []
    now = clock.wall()
    d = 0
    while d < days and len(out) < 20:
        request = build_request(s, business, service, location, start + d, candidates, names, client, now, None)
        request.need.providers_needed = max(request.need.providers_needed, len(names))
        found = slot_engine.evaluate(request).slots
        for one in found:
            if len(out) >= 20:
                break
            out.append(slot(one, candidates))
        d += 1
    return {"slots": out}


def preview(s, ask):
    if ask is None:
        raise Status(400, "Nothing to preview")
    draft = _copy(catalog.main(s))
    policy = ask.get("policy")
    if policy is not None:
        if not isinstance(policy, dict):
            raise Status(400, "policy is not an object")
        catalog.apply(policy, draft)
    service = catalog.offered(s, web.string(ask, "serviceId"))
    location = catalog.open_location(s, web.string(ask, "locationId"))
    day = parse_day(web.string(ask, "day"))
    candidates = candidates_of(s, service, [])
    zone = zones.zone_of(location.time_zone)
    # The preview is of the rules, not of the clock: a day that is already
    # half over would show most of it as too soon.
    now = zones.at(day, 0, zone) - draft.min_notice_minutes * 60000
    request = build_request(s, draft, service, location, day, candidates, [], "", now, None)
    request.explain = True
    result = slot_engine.evaluate(request)
    starts = []
    index = {}
    for i, millis in enumerate(request.starts):
        _, minute = zones.local(zone, millis)
        starts.append(minute)
        index[millis] = i
    rows = []
    for p in candidates:
        reasons = [None] * len(starts)
        for v in result.verdicts:
            at = index.get(v.start)
            if at is None:
                continue
            if len(v.provider) == 0 or v.provider == p.username:
                if reasons[at] is None or len(v.provider) == 0:
                    reasons[at] = v.reason
        rows.append({"provider": p.username, "name": p.display_name,
                     "reasons": [slot_engine.OK if r is None else r for r in reasons]})
    return {"day": zones.day_text(day), "serviceId": service.id, "starts": starts, "rows": rows,
            "bookable": len(result.slots)}


def _add(table, key, busy):
    table.setdefault(key, []).append(busy)


def build_request(s, business, service, location, day, candidates, required, client, now, skip):
    zone = zones.zone_of(location.time_zone)
    day_start = zones.at(day, 0, zone)
    day_end = zones.at(day + 1, 0, zone)
    start = day_start - MARGIN
    end = day_end + MARGIN
    r = slot_engine.Request()
    r.rules = rules(business, service, now)
    r.need = need(service, location.id)
    r.starts = starts(day, zone, business.step_minutes)
    for name in required:
        r.required.append(name)
    for trip in list(s.scalars(select(TravelTime).order_by(TravelTime.id))):
        r.travel(trip.from_location, trip.to_location, trip.minutes)
    pool = []
    if len(service.resource_kind) > 0:
        pool = list(s.scalars(select(Resource).where(
            Resource.location_id == location.id, Resource.kind == service.resource_kind,
            Resource.active == 1).order_by(Resource.id)))
    # Only the providers and resources this day's slots can use: busy time
    # is read back by those refs alone, so nobody else's matters.
    refs = [p.username for p in candidates] + [p.id for p in pool]
    near = [] if len(refs) == 0 else queries.between_for(s, start, end, refs)
    by_id = {}
    ids = []
    for a in near:
        if skip is not None and skip == a.id:
            continue
        by_id[a.id] = a
        ids.append(a.id)
    busy_by_ref = {}
    today_by_ref = {}
    if len(ids) > 0:
        taken = list(s.scalars(select(AppointmentParty).where(AppointmentParty.appointment_id.in_(ids))
                               .order_by(AppointmentParty.id)))
        counted = set()
        for party in taken:
            if party.kind == states.GUEST:
                continue
            a = by_id[party.appointment_id]
            _add(busy_by_ref, party.ref, slot_engine.Busy(a.block_start, a.block_end, slot_engine.KIND_APPOINTMENT,
                                                          a.location_id, a.group_key))
            # The seats of one group slot are one appointment of the
            # provider's day, not one each.
            key = party.ref + "|" + (a.group_key if len(a.group_key) > 0 else a.id)
            if day_start <= a.starts_at < day_end and key not in counted:
                counted.add(key)
                today_by_ref[party.ref] = today_by_ref.get(party.ref, 0) + 1
    usernames = [p.username for p in candidates]
    week_by_user = {}
    off_by_user = {}
    if len(usernames) > 0:
        for w in list(s.scalars(select(WorkingHours).where(WorkingHours.username.in_(usernames))
                                .order_by(WorkingHours.id))):
            week_by_user.setdefault(w.username, []).append(w)
        for t in list(s.scalars(select(TimeOff).where(TimeOff.username.in_(usernames), TimeOff.starts_at < end,
                                                      TimeOff.ends_at > start).order_by(TimeOff.id))):
            _add(off_by_user, t.username, slot_engine.Busy(t.starts_at, t.ends_at, slot_engine.KIND_TIME_OFF, "", ""))
        for b in list(s.scalars(select(BusyBlock).where(BusyBlock.username.in_(usernames), BusyBlock.starts_at < end,
                                                        BusyBlock.ends_at > start).order_by(BusyBlock.id))):
            _add(off_by_user, b.username, slot_engine.Busy(b.starts_at, b.ends_at, slot_engine.KIND_CALENDAR, "", ""))
    zone_cache = {}
    weekday = zones.weekday(day)
    for p in candidates:
        party = slot_engine.Party()
        party.id = p.username
        party.max_per_day = p.max_per_day
        party.max_continuous_minutes = p.max_continuous_minutes
        party.break_minutes = p.break_minutes
        party.appointments_today = today_by_ref.get(p.username, 0)
        for shift in week_by_user.get(p.username, []):
            if shift.weekday != weekday:
                continue
            there = _zone_of(s, zone_cache, shift.location_id, zone)
            party.shifts.append(slot_engine.Shift(zones.at(day, shift.start_minute, there),
                                                  zones.at(day, shift.end_minute, there), shift.location_id))
        party.busy.extend(busy_by_ref.get(p.username, []))
        party.busy.extend(off_by_user.get(p.username, []))
        r.providers.append(party)
    if len(service.resource_kind) > 0:
        for p in pool:
            res = slot_engine.Res()
            res.id = p.id
            res.busy.extend(busy_by_ref.get(res.id, []))
            r.resources.append(res)
    if client is not None and len(client) > 0:
        for a in queries.client_between(s, client, start, end):
            if skip is not None and skip == a.id:
                continue
            r.client.append(slot_engine.Busy(a.starts_at, a.ends_at, slot_engine.KIND_APPOINTMENT,
                                             a.location_id, a.group_key))
            if day_start <= a.starts_at < day_end:
                r.client_appointments_today += 1
    if service.capacity > 1:
        for a in near:
            if a.service_id == service.id and len(a.group_key) > 0 and a.group_key not in r.group_seats:
                group = s.get(GroupSlot, a.group_key)
                if group is not None and group.seats > 0:
                    r.group_seats[a.group_key] = group.seats
    return r


def rules(b, sv, now):
    r = slot_engine.Rules()
    r.now = now
    r.min_notice_minutes = sv.min_notice_minutes if sv.min_notice_minutes >= 0 else b.min_notice_minutes
    r.horizon_days = b.horizon_days
    r.client_gap_minutes = b.client_gap_minutes
    r.client_per_day = b.client_per_day
    r.min_usable_gap_minutes = b.min_usable_gap_minutes
    r.tight = catalog.TIGHT == b.packing
    return r


def need(sv, location_id):
    n = slot_engine.Need()
    n.service_id = sv.id
    n.location_id = location_id
    n.minutes = sv.minutes
    n.buffer_before = sv.buffer_before
    n.buffer_after = sv.buffer_after
    n.capacity = sv.capacity
    n.providers_needed = sv.providers_needed
    n.resource_kind = sv.resource_kind
    return n


def starts(day, zone, step):
    """The start times of one local day on the grid, in epoch milliseconds,
    skipping wall times that do not exist (a spring-forward gap)."""
    each = max(slot_engine.CELL_MINUTES, step)
    out = []
    minute = 0
    while minute < 24 * 60:
        millis = zones.at(day, minute, zone)
        d, m = zones.local(zone, millis)
        if m == minute and d == day:
            out.append(millis)
        minute += each
    return out


def candidates_of(s, service, required):
    everyone = catalog.providers_of(s, service.id)
    for name in required:
        if not _contains(everyone, name):
            raise Status(409, "That person does not offer " + service.name)
    return everyone


def parse_day(text):
    try:
        return zones.parse_day("" if text is None else text.strip())
    except zones.DateTimeError:
        raise Status(400, "A day is written yyyy-MM-dd")


def csv(text):
    out = []
    if text is None:
        return out
    for part in text.split(","):
        one = part.strip()
        if len(one) > 0 and one not in out:
            out.append(one)
    return out


def slots(found, candidates):
    return [slot(f, candidates) for f in found]


def slot(sl, candidates):
    names = []
    for id_ in sl.providers:
        name = id_
        for c in candidates:
            if c.username == id_:
                name = c.display_name
        names.append(name)
    return {"start": sl.start, "end": sl.end, "providers": list(sl.providers), "providerNames": names,
            "seatsLeft": sl.seats_left}


def _most_common(result):
    counts = {}
    best = ""
    most = 0
    for v in result.verdicts:
        reason = v.reason
        # Too soon says nothing about the day: it is just the morning that
        # has gone.
        if reason == slot_engine.OK or reason == slot_engine.TOO_SOON:
            continue
        now = counts.get(reason, 0) + 1
        counts[reason] = now
        if now > most:
            most = now
            best = reason
    return slot_engine.TOO_SOON if len(best) == 0 else best


def _zone_of(s, cache, location_id, fallback):
    known = cache.get(location_id)
    if known is None:
        there = s.get(Location, location_id)
        known = fallback if there is None else zones.zone_of(there.time_zone)
        cache[location_id] = known
    return known


def _copy(b):
    out = Business()
    for name in ("id", "time_zone", "step_minutes", "min_notice_minutes", "horizon_days", "hold_minutes",
                 "cancel_hours", "reschedule_hours", "deposit_percent", "no_show_fee_percent",
                 "client_gap_minutes", "client_per_day", "min_usable_gap_minutes", "packing", "reminder_hours"):
        setattr(out, name, getattr(b, name))
    return out


def _contains(items, username):
    for p in items:
        if p.username == username:
            return True
    return False
