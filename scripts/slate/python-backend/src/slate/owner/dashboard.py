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

"""``Dashboard``: the owner's numbers for the last four weeks."""
from sqlalchemy import select

from slate import zones
from slate.booking import queries, states
from slate.catalog import catalog
from slate.domain import AppointmentParty, Provider, Service, WorkingHours

DAYS = 28


def read(s):
    business = catalog.main(s)
    zone = catalog.zone_of_business(s)
    today = zones.today(zone)
    first = today - (DAYS - 1)
    start = zones.at(first, 0, zone)
    end = zones.at(today + 1, 0, zone)
    booked = completed = no_shows = cancelled = 0
    revenue = 0
    booked_minutes = 0
    by_day = [0] * DAYS
    by_service = {}
    by_provider = {}
    ids = []
    for a in queries.started(s, start, end):
        state = a.state
        if state == states.HELD:
            continue
        if state == states.CANCELLED:
            cancelled += 1
        else:
            booked += 1
            ids.append(a.id)
            by_service[a.service_id] = by_service.get(a.service_id, 0) + 1
            day = zones.local(zone, a.starts_at)[0] - first
            if 0 <= day < DAYS:
                by_day[day] += 1
            booked_minutes += (a.block_end - a.block_start) // 60000
        if state == states.COMPLETED:
            completed += 1
        elif state == states.NO_SHOW:
            no_shows += 1
        if a.payment_state == states.PAY_CAPTURED:
            revenue += a.deposit_cents
        if state == states.COMPLETED:
            # The rest of the price is paid on the day.
            revenue += a.price_cents - (a.deposit_cents if a.payment_state == states.PAY_CAPTURED else 0)
    if ids:
        for p in s.scalars(select(AppointmentParty).where(AppointmentParty.appointment_id.in_(ids))):
            if p.kind == states.PROVIDER:
                by_provider[p.ref] = by_provider.get(p.ref, 0) + 1
    return {"booked": booked, "completed": completed, "noShows": no_shows, "cancelled": cancelled,
            "revenueCents": revenue, "currency": business.currency,
            "utilisation": _utilisation(s, booked_minutes), "bookedByDay": by_day,
            "topServices": _top(s, by_service, True), "providerLoad": _top(s, by_provider, False)}


def _utilisation(s, booked_minutes):
    names = [p.username for p in s.scalars(select(Provider).where(Provider.active == 1))]
    if not names:
        return 0
    weekly = 0
    for w in s.scalars(select(WorkingHours).where(WorkingHours.username.in_(names))):
        weekly += w.end_minute - w.start_minute
    worked = weekly * DAYS // 7
    if worked <= 0:
        return 0
    return min(100, booked_minutes * 100 // worked)


def _top(s, counts, is_service):
    out = []
    for key, n in counts.items():
        name = key
        if is_service:
            row = s.get(Service, key)
            name = key if row is None else row.name
        else:
            row = s.get(Provider, key)
            name = key if row is None else row.display_name
        out.append({"name": name, "count": n})
    # Most first, then by name, so the order is the same on every read.
    out.sort(key=lambda e: (-e["count"], e["name"]))
    return out[:5]
