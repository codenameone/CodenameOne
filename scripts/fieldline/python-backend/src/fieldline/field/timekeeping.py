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
#
"""``Timekeeping``: labour rates, the shift and job clock, rounding, the
weekly timesheets and their cost, and the demo's past fortnight."""
from datetime import datetime, timedelta

from sqlalchemy import select

from fieldline import clock, ids
from fieldline.domain import LabourRate, Technician, TimeEntry, WorkWindow
from fieldline.field import catalog, planner
from fieldline.field.horizon import local, start_of_day, to_millis, zone
from fieldline.field.java_random import JavaRandom
from fieldline.web import Status, number

SHIFT = "SHIFT"
TRAVEL = "TRAVEL"
JOB = "JOB"


def _rate_dto(r, members):
    # RateDto
    return {"id": r.id, "name": r.name, "hourlyCents": r.hourly_cents, "overtimePct": r.overtime_pct,
            "weekendPct": r.weekend_pct, "calloutCents": r.callout_cents, "members": members}


def rates(s):
    members = {}
    for t in s.scalars(select(Technician)).all():
        members[t.rate_id] = members.get(t.rate_id, 0) + 1
    everything = sorted(s.scalars(select(LabourRate)).all(), key=lambda r: r.hourly_cents)
    return [_rate_dto(r, members.get(r.id, 0)) for r in everything]


def save_rate(s, wanted):
    if wanted is None:
        raise Status(400, "No rate sent")
    rid = wanted.get("id") if isinstance(wanted.get("id"), str) else ""
    r = None if len(rid) == 0 else s.get(LabourRate, rid)
    if len(rid) > 0 and r is None:
        raise Status(404, "No such rate")
    name = wanted.get("name").strip() if isinstance(wanted.get("name"), str) else ""
    if len(name) == 0:
        if r is None:
            raise Status(400, "Name the rate")
        for t in s.scalars(select(Technician)).all():
            if r.id == t.rate_id:
                raise Status(409, "Move " + t.name + " to another rate first")
        s.delete(r)
        s.flush()
        return rates(s)
    hourly = number(wanted, "hourlyCents")
    if hourly < 100 or hourly > 100000:
        raise Status(400, "The hourly rate is between 1.00 and 1000.00")
    overtime = number(wanted, "overtimePct")
    weekend = number(wanted, "weekendPct")
    if overtime < 100 or overtime > 300 or weekend < 100 or weekend > 300:
        raise Status(400, "Overtime and weekend rates are 100% to 300% of the hourly rate")
    callout = number(wanted, "calloutCents")
    if callout < 0 or callout > 100000:
        raise Status(400, "The call-out fee is between 0 and 1000.00")
    if r is None:
        r = LabourRate(id="rate" + ids.next_id()[:8])
        s.add(r)
    r.name = name[:80]
    r.hourly_cents = hourly
    r.overtime_pct = overtime
    r.weekend_pct = weekend
    r.callout_cents = callout
    s.flush()
    return rates(s)


def _open_entries(s, tech_id):
    return list(s.scalars(select(TimeEntry).where(TimeEntry.tech_id == tech_id, TimeEntry.end_at == 0)
                          .order_by(TimeEntry.start_at)).all())


def clocked_in_at(s, tech_id):
    shift = _open_shift(s, tech_id, planner.policy(s))
    return 0 if shift is None else shift.start_at


def clock_in_out(s, tech_id, clock_in):
    p = planner.policy(s)
    now = clock.wall()
    shift = _open_shift(s, tech_id, p)
    if clock_in:
        if shift is None:
            _open(s, tech_id, SHIFT, "", round_time(now, p))
        return
    if shift is not None:
        _close_all(s, tech_id, max(shift.start_at, round_time(now, p)))


def job_status(s, tech_id, job_id, status):
    if not tech_id:
        return
    p = planner.policy(s)
    now = round_time(clock.wall(), p)
    if status == catalog.EN_ROUTE:
        if _open_shift(s, tech_id, p) is None:
            _open(s, tech_id, SHIFT, "", now)
        _close_work(s, tech_id, now)
        _open(s, tech_id, TRAVEL, job_id, now)
    elif status == catalog.ON_SITE:
        if _open_shift(s, tech_id, p) is None:
            _open(s, tech_id, SHIFT, "", now)
        _close_work(s, tech_id, now)
        _open(s, tech_id, JOB, job_id, now)
    elif status == catalog.COMPLETED:
        # A shift that was forgotten ends its work where it ends.
        _open_shift(s, tech_id, p)
        _close_work(s, tech_id, now)


def _open_shift(s, tech_id, p):
    length = p.auto_clock_out_hours * 3600000
    now = clock.wall()
    still_open = []
    forgotten = 0
    entries = _open_entries(s, tech_id)
    shifts = [e for e in entries if e.kind == SHIFT]
    for e in shifts:
        # The forgotten ones first: an old one must not take the place of the
        # shift that is worked now.
        limit = e.start_at + length
        if now > limit:
            e.end_at = limit
            for work in entries:
                # What began in a later shift is that one's.
                if work.kind != SHIFT and work.end_at == 0 and work.start_at <= limit \
                        and not any(e.start_at < other.start_at <= work.start_at for other in shifts):
                    work.end_at = limit
            forgotten = max(forgotten, limit)
        else:
            still_open.append(e)
    # Two racing clock-ins can open two shifts; the earliest stands and any other
    # closes empty.
    shift = min(still_open, key=lambda e: (e.start_at, e.id), default=None)
    for e in still_open:
        if e is not shift:
            e.end_at = e.start_at
    s.flush()
    if shift is None and forgotten:
        _close_work(s, tech_id, forgotten)
    return shift


def _open(s, tech_id, kind, job_id, at):
    s.add(TimeEntry(id="te" + ids.next_id()[:14], tech_id=tech_id, kind=kind, job_id=job_id or "", start_at=at,
                    end_at=0))
    s.flush()


def _close_work(s, tech_id, at):
    for e in _open_entries(s, tech_id):
        if e.kind != SHIFT:
            e.end_at = max(e.start_at, at)
    s.flush()


def _close_all(s, tech_id, at):
    for e in _open_entries(s, tech_id):
        e.end_at = max(e.start_at, at)
    s.flush()


def _shift_span(start, end, p, z):
    minutes = (end - start) // 60000
    unpaid = p.break_minutes if minutes > p.break_after_minutes else 0
    on_weekend = weekend_minutes(start, end, z)
    return [minutes, unpaid, on_weekend - (0 if minutes == 0 else unpaid * on_weekend // minutes)]


def monday(day):
    return day - timedelta(days=day.isoweekday() - 1)


def weekend_minutes(start, end, z):
    total = 0
    at = start
    while at < end:
        here = local(at, z)
        nxt = min(end, start_of_day(here.date() + timedelta(days=1), z))
        if here.isoweekday() >= 6:
            total += (nxt - at) // 60000
        at = nxt
    return total


def round_time(millis, p):
    step = max(1, p.time_rounding_minutes) * 60000
    return (millis + step // 2) // step * step


def week_start(millis):
    z = zone()
    d = monday(local(clock.wall() if millis <= 0 else millis, z).date())
    return start_of_day(d, z)


def timesheets(s, week):
    p = planner.policy(s)
    z = zone()
    frm = week_start(week)
    to = start_of_day(local(frm, z).date() + timedelta(days=7), z)
    now = clock.wall()
    rate_map = {r.id: r for r in s.scalars(select(LabourRate)).all()}
    crew = sorted(s.scalars(select(Technician)).all(), key=lambda t: t.name)
    rows = []
    total = 0
    for t in crew:
        worked = list(s.scalars(select(TimeEntry).where(TimeEntry.tech_id == t.id, TimeEntry.start_at >= frm,
                                                        TimeEntry.start_at < to).order_by(TimeEntry.start_at)).all())
        if not t.active and not worked:
            continue
        planned = 0
        for w in s.scalars(select(WorkWindow).where(WorkWindow.tech_id == t.id)
                           .order_by(WorkWindow.weekday, WorkWindow.start_minute)).all():
            span = w.end_minute - w.start_minute
            planned += span - (p.break_minutes if span > p.break_after_minutes else 0)
        callouts = 0
        for job in planner.planned_for(s, t.id, frm, to):
            if job.priority >= 4 and job.status == catalog.COMPLETED:
                callouts += 1
        shift = travel = on_job = breaks = weekend = 0
        entries = []
        shift_from = -1
        shift_to = -1
        travel_covered = 0
        job_covered = 0
        for e in worked:
            end = e.end_at if e.end_at > 0 else min(now, e.start_at + p.auto_clock_out_hours * 3600000)
            # TimeEntryDto
            entries.append({"kind": e.kind, "start": e.start_at, "end": e.end_at, "jobId": e.job_id})
            if e.kind == SHIFT:
                if end <= e.start_at:
                    continue
                if shift_to >= 0 and e.start_at <= shift_to:
                    shift_to = max(shift_to, end)
                    continue
                if shift_to >= 0:
                    span = _shift_span(shift_from, shift_to, p, z)
                    shift += span[0]
                    breaks += span[1]
                    weekend += span[2]
                shift_from = e.start_at
                shift_to = end
            elif e.kind == TRAVEL:
                start = max(e.start_at, travel_covered)
                if end > start:
                    travel += (end - start) // 60000
                    travel_covered = end
            else:
                start = max(e.start_at, job_covered)
                if end > start:
                    on_job += (end - start) // 60000
                    job_covered = end
        if shift_to >= 0:
            span = _shift_span(shift_from, shift_to, p, z)
            shift += span[0]
            breaks += span[1]
            weekend += span[2]
        paid = shift - breaks
        weekday = paid - weekend
        overtime = max(0, weekday - t.regular_minutes_per_week)
        r = rate_map.get(t.rate_id)
        c = 0 if r is None else cost(r, weekday - overtime, overtime, weekend, callouts)
        total += c
        # TimesheetRowDto
        rows.append({"techId": t.id, "name": t.name, "rateName": "" if r is None else r.name,
                     "plannedMinutes": planned, "shiftMinutes": shift, "travelMinutes": travel,
                     "jobMinutes": on_job, "breakMinutes": breaks, "overtimeMinutes": overtime,
                     "weekendMinutes": weekend, "callouts": callouts, "costCents": c, "entries": entries})
    # TimesheetDto
    return {"weekStart": frm, "rows": rows, "totalCostCents": total}


def _jdiv(a, b):
    q = abs(a) // abs(b)
    return q if (a >= 0) == (b >= 0) else -q


def cost(r, regular, overtime, weekend, callouts):
    weighted = regular * 100 + overtime * r.overtime_pct + weekend * r.weekend_pct
    return _jdiv(_jdiv(weighted * r.hourly_cents, 100) + 30, 60) + callouts * r.callout_cents


def planned_cost(r, minutes):
    return 0 if r is None else cost(r, minutes, 0, 0, 0)


def rate_of_technician(s):
    by_id = {r.id: r for r in s.scalars(select(LabourRate)).all()}
    out = {}
    for t in s.scalars(select(Technician)).all():
        r = by_id.get(t.rate_id)
        if r is not None:
            out[t.id] = r
    return out


def seed_rates(s):
    table = [["rate-apprentice", "Apprentice", 2600, 150, 175, 4000],
             ["rate-standard", "Technician", 4200, 150, 200, 6500],
             ["rate-senior", "Senior / certified", 5600, 150, 200, 8500]]
    out = []
    for row in table:
        s.add(LabourRate(id=row[0], name=row[1], hourly_cents=row[2], overtime_pct=row[3], weekend_pct=row[4],
                         callout_cents=row[5]))
        out.append(row[0])
    s.flush()
    return out


def seed_history(s, t, first_hour, last_hour, index):
    z = zone()
    random = JavaRandom(4241 + index)
    today = local(clock.wall(), z).date()
    d = monday(today) - timedelta(days=7)
    while d < today:
        dow = d.isoweekday()
        saturday = dow == 6 and index == 4
        if dow == 7 or (dow == 6 and not saturday):
            d += timedelta(days=1)
            continue
        # What the clocks show, also on the day they change.
        base = datetime(d.year, d.month, d.day)
        start = 9 * 60 if saturday else first_hour * 60 - 10 + random.next_int(25)
        end = 13 * 60 if saturday else last_hour * 60 - 20 + random.next_int(110 if index % 3 == 0 else 45)
        sm = to_millis((base + timedelta(minutes=start)).replace(tzinfo=z)) // 60000 * 60000
        em = to_millis((base + timedelta(minutes=end)).replace(tzinfo=z)) // 60000 * 60000
        _entry(s, t.id, SHIFT, "", sm, em)
        at = sm + (5 + random.next_int(10)) * 60000
        drive = True
        while at < em - 30 * 60000:
            length = (15 + random.next_int(25) if drive else 50 + random.next_int(80)) * 60000
            stop = min(em - 10 * 60000, at + length)
            _entry(s, t.id, TRAVEL if drive else JOB, "", at, stop)
            at = stop + (0 if drive else (30 if random.next_int(4) == 0 else 5) * 60000)
            drive = not drive
        d += timedelta(days=1)


def _entry(s, tech_id, kind, job_id, start, end):
    s.add(TimeEntry(id="te" + ids.next_id()[:14], tech_id=tech_id, kind=kind, job_id=job_id, start_at=start,
                    end_at=end))
