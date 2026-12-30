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
"""``Planner``: builds the scheduling problem from the database, runs the
shared scheduler, writes the plan back and keeps the history of every run.

One plan is written at a time (the Java server's ``synchronized (lock)``);
each run commits before the board is told about it."""
import math
import threading

from sqlalchemy import delete, func, or_, select

from fieldline import clock, config, ids
from fieldline.domain import (Job, LabourRate, PlannedBreak, PlannerPolicy, Profile, ScheduleChange, ScheduleRun,
                              Signature, Site, Technician, TimeOff, WorkWindow)
from fieldline.field import catalog, scheduler
from fieldline.field.horizon import Horizon, end_of_day, parse_date
from fieldline.web import Status, number

HORIZON_DAYS = 7
OPTIMIZE = "OPTIMIZE"
ABSENCE = "ABSENCE"
MOVE = "MOVE"
TIME_OFF = "TIME_OFF"
AVAILABILITY = "AVAILABILITY"
NEW_JOB = "NEW_JOB"
CREW = "CREW"
POLICY = "POLICY"
LOW_PCT = 55
HIGH_PCT = 90
POLICY_ID = "default"
_MAX_INT = 2147483647

_lock = threading.RLock()


def iterations():
    return max(50, int(config.get("fieldline.scheduler.iterations", "2500")))


def horizon(days=HORIZON_DAYS):
    return Horizon.of(clock.wall(), days)


def jround(x):
    """``Math.round``."""
    return int(math.floor(x + 0.5))


def jdiv(a, b):
    """Java's int division, which truncates toward zero."""
    q = abs(a) // abs(b)
    return q if (a >= 0) == (b >= 0) else -q


# ----------------------------------------------------------------------------- repositories

def jobs_in_span(s, start, end):
    return list(s.scalars(select(Job).where(or_((Job.window_end > start) & (Job.window_start < end),
                                                (Job.planned_start >= start) & (Job.planned_start < end)))
                          .order_by(Job.planned_start, Job.id)).all())


def planned_for(s, tech_id, start, end):
    return list(s.scalars(select(Job).where(Job.tech_id == tech_id, Job.planned_start >= start,
                                            Job.planned_start < end).order_by(Job.planned_start)).all())


def active_technicians(s):
    return list(s.scalars(select(Technician).where(Technician.active == 1)
                          .order_by(Technician.name, Technician.id)).all())


def time_off_overlapping(s, start, end):
    return list(s.scalars(select(TimeOff).where(TimeOff.end_at > start, TimeOff.start_at < end)
                          .order_by(TimeOff.start_at)).all())


def breaks_overlapping(s, start, end):
    return list(s.scalars(select(PlannedBreak).where(PlannedBreak.end_at > start, PlannedBreak.start_at < end)
                          .order_by(PlannedBreak.start_at)).all())


# ----------------------------------------------------------------------------- policy

def policy(s):
    p = s.get(PlannerPolicy, POLICY_ID)
    return p if p is not None else _default_policy()


def _default_policy():
    # PlannerPolicy's field initializers.
    return PlannerPolicy(id=POLICY_ID, break_minutes=30, break_after_minutes=180, break_before_minutes=300,
                         strict_territories=0, travel_weight=10, overtime_weight=15, lateness_weight=30,
                         continuity_weight=300, balance_weight=40, territory_weight=400, urgent_sla_hours=4,
                         routine_sla_hours=72, updated_at=0, rush_am_from=420, rush_am_to=570, rush_pm_from=960,
                         rush_pm_to=1110, rush_extra_pct=25, time_rounding_minutes=15, auto_clock_out_hours=12)


def policy_dto(p):
    # PolicyDto
    return {"breakMinutes": p.break_minutes, "breakAfterMinutes": p.break_after_minutes,
            "breakBeforeMinutes": p.break_before_minutes, "strictTerritories": bool(p.strict_territories),
            "travelWeight": p.travel_weight, "overtimeWeight": p.overtime_weight,
            "latenessWeight": p.lateness_weight, "continuityWeight": p.continuity_weight,
            "balanceWeight": p.balance_weight, "territoryWeight": p.territory_weight,
            "urgentSlaHours": p.urgent_sla_hours, "routineSlaHours": p.routine_sla_hours,
            "rushAmFrom": p.rush_am_from, "rushAmTo": p.rush_am_to, "rushPmFrom": p.rush_pm_from,
            "rushPmTo": p.rush_pm_to, "rushExtraPct": p.rush_extra_pct,
            "timeRoundingMinutes": p.time_rounding_minutes, "autoClockOutHours": p.auto_clock_out_hours}


def change_policy(s, wanted, actor):
    if wanted is None:
        raise Status(400, "No rules sent")

    def n(name):
        return number(wanted, name)

    if n("breakMinutes") < 0 or n("breakMinutes") > 90:
        raise Status(400, "Keep the break between 0 and 90 minutes")
    if n("breakAfterMinutes") < 60 or n("breakBeforeMinutes") < n("breakAfterMinutes") \
            or n("breakBeforeMinutes") > 8 * 60:
        raise Status(400, "The break has to start between 1 and 8 hours into the shift, earliest first")
    for w in (n("travelWeight"), n("overtimeWeight"), n("latenessWeight"), n("continuityWeight"),
              n("balanceWeight"), n("territoryWeight")):
        if w < 0 or w > 2000:
            raise Status(400, "Each weight is between 0 and 2000")
    if n("urgentSlaHours") < 1 or n("routineSlaHours") < n("urgentSlaHours") or n("routineSlaHours") > 24 * 30:
        raise Status(400, "Urgent jobs need an SLA of at least an hour, and no longer than routine ones")
    rush = [n("rushAmFrom"), n("rushAmTo"), n("rushPmFrom"), n("rushPmTo")]
    for m in rush:
        if m < 0 or m > 24 * 60:
            raise Status(400, "Rush hours are times of the day")
    if rush[1] < rush[0] or rush[3] < rush[2] or rush[2] < rush[1]:
        raise Status(400, "Each rush hour ends after it starts, and the morning one comes first")
    if n("rushExtraPct") < 0 or n("rushExtraPct") > 200:
        raise Status(400, "Rush-hour traffic adds between 0% and 200%")
    # One at a time, or what two of them send could end up mixed. See publish.
    s.commit()
    with _lock:
        out = _store_policy(s, wanted, n, rush)
        s.commit()
    repair(s, POLICY, "Re-planned under new rules", actor)
    return out


def _store_policy(s, wanted, n, rush):
    stored = s.get(PlannerPolicy, POLICY_ID, populate_existing=True)
    fresh = stored is None
    if fresh:
        stored = _default_policy()
    rounding = stored.time_rounding_minutes if n("timeRoundingMinutes") == 0 else n("timeRoundingMinutes")
    auto_out = stored.auto_clock_out_hours if n("autoClockOutHours") == 0 else n("autoClockOutHours")
    if rounding not in (1, 5, 6, 10, 15, 30):
        raise Status(400, "Round clocked time to 1, 5, 6, 10, 15 or 30 minutes")
    if auto_out < 4 or auto_out > 24:
        raise Status(400, "Close a forgotten shift after 4 to 24 hours")
    p = stored
    p.break_minutes = n("breakMinutes")
    p.break_after_minutes = n("breakAfterMinutes")
    p.break_before_minutes = n("breakBeforeMinutes")
    p.strict_territories = 1 if wanted.get("strictTerritories") is True else 0
    p.travel_weight = n("travelWeight")
    p.overtime_weight = n("overtimeWeight")
    p.lateness_weight = n("latenessWeight")
    p.continuity_weight = n("continuityWeight")
    p.balance_weight = n("balanceWeight")
    p.territory_weight = n("territoryWeight")
    p.urgent_sla_hours = n("urgentSlaHours")
    p.routine_sla_hours = n("routineSlaHours")
    p.rush_am_from, p.rush_am_to, p.rush_pm_from, p.rush_pm_to = rush
    p.rush_extra_pct = n("rushExtraPct")
    p.time_rounding_minutes = rounding
    p.auto_clock_out_hours = auto_out
    p.updated_at = clock.wall()
    if fresh:
        s.add(p)
    s.flush()
    return policy_dto(p)


# ----------------------------------------------------------------------------- model

class Model:
    def __init__(self):
        self.horizon = None
        self.problem = None
        self.published = None
        self.now = 0
        self.jobs = {}
        self.techs = {}
        self.sites = {}
        self.available = {}
        self.scheduled = []
        self.crew = []
        self.travel = None
        self.available_minutes = 0
        self.weights = None
        self.policy = None
        self.capacity = []
        self.tech_capacity = {}


class Pin:
    def __init__(self, job_id, tech_id, start):
        self.job_id = job_id
        self.tech_id = tech_id
        self.start = start


def make_problem(m, work):
    """``work`` a Java list of scheduler jobs."""
    p = m.policy
    starts = None
    if m.horizon is not None:
        starts = [m.horizon.minute(m.horizon.day_start(d)) for d in range(m.horizon.days() + 1)]
    rush = None if p is None else (p.rush_extra_pct, p.rush_am_from, p.rush_am_to, p.rush_pm_from, p.rush_pm_to)
    return scheduler.problem(m.crew, work, m.travel, m.weights, starts, rush)


def weights_of(p):
    return scheduler.weights(p.travel_weight, p.overtime_weight, p.lateness_weight, p.continuity_weight,
                             p.balance_weight, p.territory_weight, bool(p.strict_territories))


def micro(degrees):
    return jround(degrees * 1000000.0)


def model(s, pin, span=None):
    h = span if span is not None else horizon()
    m = Model()
    m.horizon = h
    m.policy = policy(s)
    m.weights = weights_of(m.policy)
    m.capacity = [0] * h.days()
    m.now = h.minute(clock.wall())
    weeks = {}
    for w in s.scalars(select(WorkWindow).order_by(WorkWindow.tech_id, WorkWindow.weekday,
                                                   WorkWindow.start_minute)).all():
        weeks.setdefault(w.tech_id, []).append(w)
    offs = {}
    for off in time_off_overlapping(s, h.origin(), h.end()):
        if off.status != catalog.APPROVED:
            continue
        offs.setdefault(off.tech_id, []).append(off)
    worked = worked_this_week(s, h)
    lat_sum = 0.0
    horizon_minutes = h.minute(h.end())
    pol = m.policy
    for t in active_technicians(s):
        m.techs[t.id] = t
        lat_sum += t.home_lat
        lunch = (pol.break_minutes, pol.break_after_minutes, pol.break_before_minutes) \
            if pol.break_minutes > 0 else None
        certs = [(_index(catalog.CERTIFICATIONS, c[0]), until(c[1], h)) for c in catalog.certifications(t.certifications)]
        spans = []
        available = []
        week = weeks.get(t.id)
        away = offs.get(t.id)
        for d in range(h.days() if week is not None else 0):
            for w in week:
                if w.weekday != h.weekday(d):
                    continue
                start = h.at(d, w.start_minute)
                end = h.at(d, w.end_minute)
                if end <= start:
                    # All of it is in the hour the clocks skip.
                    continue
                available.append((start, end))
                spans.append((start, end))
                free = end - start - overlap(away, h, start, end)
                if free > pol.break_after_minutes:
                    free -= pol.break_minutes
                free = max(0, min(free, t.max_minutes_per_day))
                m.available_minutes += free
                m.capacity[d] += free
                m.tech_capacity[t.id] = m.tech_capacity.get(t.id, 0) + free
        away_spans = []
        for off in away or []:
            start = max(0, h.minute(off.start_at))
            end = min(horizon_minutes, h.minute(off.end_at))
            if end > start:
                away_spans.append((start, end))
        m.available[t.id] = spans
        m.crew.append(scheduler.technician(
            t.id, t.name, catalog.mask(t.skills), micro(t.home_lat), micro(t.home_lng),
            weekly(t.regular_minutes_per_week, h, worked.get(t.id)), weekly(t.max_minutes_per_week, h, worked.get(t.id)),
            t.max_drive_minutes, max(1, t.max_jobs_per_day), max(60, t.max_minutes_per_day),
            catalog.territory_mask(t.territories), lunch, certs, available, away_spans))
    lat = catalog.DEPOT_LAT if not m.techs else lat_sum / len(m.techs)
    m.travel = scheduler.travel(jround(math.cos(lat * 0.017453292519943295) * 1000))
    visits = []
    in_span = jobs_in_span(s, h.origin(), h.end())
    site_ids = set(job.site_id for job in in_span)
    if site_ids:
        for site in s.scalars(select(Site).where(Site.id.in_(sorted(site_ids)))).all():
            m.sites[site.id] = site
    scheduled = []
    for job in in_span:
        if not catalog.is_plannable(job.status):
            continue
        site = m.sites.get(job.site_id)
        if site is None:
            continue
        pinned = pin is not None and pin.job_id == job.id
        started = catalog.is_under_way(job.status) and job.tech_id in m.techs
        if not started and catalog.is_under_way(job.status) and s.get(Signature, job.id) is not None:
            # Its technician works here no more, but the customer signed for them:
            # the office closes it.
            continue
        earliest = max(0, h.minute(job.window_start))
        latest = min(horizon_minutes, h.minute(job.window_end)) - job.duration_minutes
        if not started and not pinned:
            earliest = max(earliest, m.now)
        due = h.minute(job.due_at) if job.due_at > 0 else _MAX_INT // 4
        if latest < earliest and not started and not pinned:
            due = min(due, max(0, h.minute(job.window_end)))
            earliest = m.now
            latest = horizon_minutes - job.duration_minutes
            if latest < earliest:
                continue
        m.jobs[job.id] = job
        pin_to = None
        if pinned:
            pin_to = (pin.tech_id, h.minute(pin.start))
        elif started:
            began = job.actual_start if job.actual_start > 0 else job.planned_start
            pin_to = (job.tech_id, max(0, h.minute(began)))
        scheduled.append(scheduler.job(
            job.id, micro(site.lat), micro(site.lng), job.duration_minutes, catalog.mask(job.skills),
            max(1, min(5, job.priority)), earliest, max(earliest, latest), catalog.cert_mask(job.certifications),
            catalog.territory_mask(catalog.territory_of(site.lat, site.lng)), due, catalog.split(job.excluded_techs),
            job.after_job_id, pin_to))
        if not pinned and job.tech_id in m.techs and job.planned_start > 0:
            visits.append((job.id, job.tech_id, h.minute(job.planned_start), h.minute(job.planned_end),
                           job.travel_before, job.sequence))
    m.scheduled = scheduler.java_list(scheduled)
    m.published = scheduler.published(visits)
    m.problem = make_problem(m, m.scheduled)
    return m


def weekly(per_week, h, worked_so_far):
    share = jdiv(per_week * h.days(), 7)
    if h.days() <= 7:
        share = min(share, per_week - (0 if worked_so_far is None else worked_so_far))
    return max(0, share)


def worked_this_week(s, h):
    out = {}
    back = h.weekday(0) - 1
    for job in jobs_in_span(s, h.day_start(-back), h.day_start(1)):
        if len(job.tech_id) == 0 or job.actual_start <= 0:
            continue
        end = job.actual_end if job.actual_end > 0 else clock.wall()
        minutes = jdiv(end - job.actual_start, 60000) + job.travel_before
        out[job.tech_id] = out.get(job.tech_id, 0) + max(0, minutes)
    return out


def lapsed_by(date, millis):
    if not date:
        return False
    try:
        return end_of_day(parse_date(date)) <= millis
    except ValueError:
        return True


def _index(table, code):
    return table.index(code) if code in table else 0


def until(date, h):
    if not date:
        return _MAX_INT
    try:
        end = end_of_day(parse_date(date), h.zone())
    except ValueError:
        return -1
    if end >= h.end():
        return _MAX_INT
    return max(-1, h.minute(end) - 1)


def overlap(away, h, start, end):
    out = 0
    for off in away or []:
        a = max(start, h.minute(off.start_at))
        b = min(end, h.minute(off.end_at))
        if b > a:
            out += b - a
    return min(out, end - start)


# ----------------------------------------------------------------------------- KPIs

def kpis(m, plan):
    urgent = 0
    for job_id in plan.unassigned:
        job = m.jobs.get(job_id)
        if job is not None and job.priority >= 4:
            urgent += 1
    busy = 0
    for v in plan.visits:
        busy += v.end - v.start
    utilization = 0 if m.available_minutes <= 0 else int(min(100, jround(busy * 100.0 / m.available_minutes)))
    # KpiDto
    return {"scheduled": len(plan.visits), "unassigned": len(plan.unassigned), "driveMinutes": plan.drive_minutes,
            "overtimeMinutes": plan.overtime_minutes, "utilizationPct": utilization, "highPriorityOpen": urgent,
            "lateJobs": plan.late_jobs}


def current_kpis(s):
    m = model(s, None)
    return kpis(m, scheduler.evaluate(m.problem, m.published))


_KPI_KEYS = ["scheduled", "unassigned", "driveMinutes", "overtimeMinutes", "utilizationPct", "highPriorityOpen",
             "lateJobs"]


def encode(k):
    return ",".join(str(k[key]) for key in _KPI_KEYS)


def decode(text):
    v = [0] * 7
    parts = catalog.split(text)
    for i in range(min(len(v), len(parts))):
        try:
            v[i] = _parse_int(parts[i])
        except ValueError:
            v[i] = 0
    return dict(zip(_KPI_KEYS, v))


def _parse_int(text):
    """``Integer.parseInt``: an optional sign and decimal digits only."""
    body = text[1:] if text[:1] in ("-", "+") else text
    if not body or any(c < "0" or c > "9" for c in body):
        raise ValueError(text)
    value = int(text)
    if value < -2147483648 or value > _MAX_INT:
        raise ValueError(text)
    return value


# ----------------------------------------------------------------------------- staffing

def staffing(s, days):
    from fieldline.field import crew, timekeeping
    h = horizon(days)
    m = model(s, None, h)
    plan, _ = scheduler.replan(m.problem, m.published, 104729, max(200, iterations() // 3))
    n = h.days()
    demand = [0] * n
    work = [0] * n
    drive = [0] * n
    open_ = [0] * n
    skill_demand = {}
    for job in m.jobs.values():
        d = h.day(job.window_start)
        demand[d] += job.duration_minutes
        for skill in catalog.split(job.skills):
            skill_demand[skill] = skill_demand.get(skill, 0) + job.duration_minutes
    per_tech = {}
    for v in plan.visits:
        d = h.day(h.millis(v.start))
        work[d] += v.end - v.start
        drive[d] += v.travel_before
        t = per_tech.setdefault(v.tech_id, [0, 0, 0])
        t[0] += v.end - v.start
        t[1] += v.travel_before
        t[2] += 1
    for job_id in plan.unassigned:
        job = m.jobs.get(job_id)
        if job is not None:
            open_[h.day(job.window_start)] += job.duration_minutes
    day_rows = [{"day": h.day_start(d), "capacityMinutes": m.capacity[d], "demandMinutes": demand[d],
                 "workMinutes": work[d], "driveMinutes": drive[d], "unassignedMinutes": open_[d]} for d in range(n)]
    skill_rows = []
    for skill in catalog.SKILLS:
        people = 0
        hours = 0
        for t in m.techs.values():
            if catalog.mask(t.skills) & catalog.mask(skill):
                people += 1
                hours += m.tech_capacity.get(t.id, 0)
        skill_rows.append({"skill": skill, "technicians": people, "capacityMinutes": hours,
                           "demandMinutes": skill_demand.get(skill, 0)})
    tech_rows = []
    for t in sorted(m.techs.values(), key=lambda x: x.name):
        v = per_tech.get(t.id)
        busy = 0 if v is None else v[0] + v[1]
        regular = jdiv(t.regular_minutes_per_week * n, 7)
        tech_rows.append({"id": t.id, "name": t.name, "color": crew.hex_color(t.color),
                          "availableMinutes": m.tech_capacity.get(t.id, 0), "workMinutes": 0 if v is None else v[0],
                          "driveMinutes": 0 if v is None else v[1], "overtimeMinutes": max(0, busy - regular),
                          "jobs": 0 if v is None else v[2]})
    due = 0
    late = 0
    for v in plan.visits:
        job = m.jobs.get(v.job_id)
        if job is not None and job.due_at > 0:
            due += 1
            if h.millis(v.end) > job.due_at:
                late += 1
    counts = {}
    order = []
    for r in plan.reasons:
        had = counts.get(r.code)
        if had is None:
            order.append(r.code)
        counts[r.code] = {"code": r.code, "text": r.text, "jobs": 1 if had is None else had["jobs"] + 1}
    reason_rows = [counts[code] for code in order]
    reason_rows.sort(key=lambda r: -r["jobs"])
    unplaced = len(plan.unassigned)
    by_id = {}
    for r in s.scalars(select(LabourRate)).all():
        by_id[r.id] = r
    cost = 0
    for tech_id, v in per_tech.items():
        tech = m.techs.get(tech_id)
        if tech is not None:
            cost += timekeeping.planned_cost(by_id.get(tech.rate_id), v[0] + v[1])
    # StaffingDto
    return {"from": h.origin(), "lowPct": LOW_PCT, "highPct": HIGH_PCT, "days": day_rows, "skills": skill_rows,
            "technicians": tech_rows, "jobsDue": due + unplaced, "onTime": due - late, "late": late,
            "unassigned": unplaced, "reasons": reason_rows, "plannedCostCents": cost}


# ----------------------------------------------------------------------------- solving and writing

class Outcome:
    def __init__(self):
        self.model = None
        self.before = None
        self.after = None
        self.changes = []
        self.operators = ""
        self.millis = 0


def solve(s, pin, from_scratch_too, budget):
    o = Outcome()
    t0 = clock.wall()
    m = model(s, pin)
    o.model = m
    o.before = scheduler.evaluate(m.problem, m.published)
    carried = scheduler.carry_over(m.scheduled, m.published, m.now)
    p = make_problem(m, carried)
    seed = 7919 * (s.scalar(select(func.count()).select_from(ScheduleRun)) + 1)
    repaired, changes = scheduler.replan(p, m.published, seed, budget)
    o.after = repaired
    o.changes = changes
    o.operators = "repair"
    if from_scratch_too:
        fresh, report = scheduler.from_scratch(p, seed + 1, budget)
        if fresh.cost < repaired.cost:
            o.after = fresh
            o.changes = scheduler.compare(p, m.published, fresh)
            o.operators = "from scratch: " + report
    m.problem = p
    o.millis = clock.wall() - t0
    return o


def _facts(job):
    """What a plan was made from."""
    return (job.status, job.tech_id, job.planned_start, job.planned_end, job.travel_before, job.sequence,
            job.actual_start, job.site_id, job.duration_minutes, job.priority, job.skills, job.window_start,
            job.window_end, job.due_at, job.certifications, job.excluded_techs, job.after_job_id)


def _outdated(s, o):
    """Whether somebody changed a job while the plan was made. From here on nobody
    does until this is over, so a second plan is never outdated."""
    planned = o.model.jobs
    if not planned:
        return False
    s.flush()
    before = {job_id: _facts(job) for job_id, job in planned.items()}
    for job in planned.values():
        s.expire(job)
    now = {job.id: _facts(job) for job in s.scalars(
        select(Job).where(Job.id.in_(sorted(planned))).order_by(Job.id).with_for_update()).all()}
    return now != before


def plan(s, from_scratch_too, budget):
    """``solve``, from the jobs as they are when it is written."""
    o = solve(s, None, from_scratch_too, budget)
    return solve(s, None, from_scratch_too, budget) if _outdated(s, o) else o


def write(s, o, kind, summary, actor):
    m = o.model
    h = m.horizon
    now = clock.wall()
    placed = set()
    for v in o.after.visits:
        job = m.jobs.get(v.job_id)
        if job is None:
            continue
        placed.add(v.job_id)
        if v.tech_id != job.tech_id and len(job.tech_id) > 0:
            job.previous_tech_id = job.tech_id
        job.tech_id = v.tech_id
        job.planned_start = h.millis(v.start)
        job.planned_end = h.millis(v.end)
        job.travel_before = v.travel_before
        job.sequence = v.sequence
        job.unassigned_reason = ""
        if job.status == catalog.UNASSIGNED:
            job.status = catalog.SCHEDULED
        job.updated_at = now
    why = {}
    for r in o.after.reasons:
        why[r.job_id] = r.text
    for job in m.jobs.values():
        if job.id in placed or catalog.is_under_way(job.status):
            continue
        reason = why.get(job.id)
        job.unassigned_reason = "" if reason is None else reason[:160]
        if len(job.tech_id) > 0:
            job.previous_tech_id = job.tech_id
        job.tech_id = ""
        job.planned_start = 0
        job.planned_end = 0
        job.travel_before = 0
        job.sequence = 0
        job.status = catalog.UNASSIGNED
        job.updated_at = now
    s.execute(delete(PlannedBreak))
    for br in o.after.breaks:
        s.add(PlannedBreak(id="b" + ids.next_id()[:14], tech_id=br.tech_id, start_at=h.millis(br.start),
                           end_at=h.millis(br.end)))
    before = kpis(m, o.before)
    after = kpis(m, o.after)
    # An account that was closed while this was worked out stays out of it.
    if actor and "@" in actor and s.get(Profile, actor, with_for_update=True, populate_existing=True) is None:
        actor = ""
    run = ScheduleRun(id="r" + ids.next_id()[:12], ran_at=now, kind=kind, summary=summary[:500],
                      before_kpis=encode(before), after_kpis=encode(after), operators=o.operators[:500],
                      iterations=iterations(), millis=o.millis, actor="" if actor is None else actor)
    s.add(run)
    out = []
    names = _names(s)
    n = 0
    for c in o.changes:
        job = m.jobs.get(c.job_id)
        row = ScheduleChange(id="%s:%d" % (run.id, n), run_id=run.id, job_id=c.job_id,
                             job_title=c.job_id if job is None else job.title,
                             from_tech="" if c.from_tech is None else c.from_tech,
                             to_tech="" if c.to_tech is None else c.to_tech,
                             from_start=0 if c.from_start < 0 else h.millis(c.from_start),
                             to_start=0 if c.to_start < 0 else h.millis(c.to_start),
                             reason=("" if c.reason is None else c.reason)[:255])
        n += 1
        s.add(row)
        out.append(change_dto(row, names))
    s.flush()
    return run_dto_of(run.id, run.ran_at, kind, run.summary, before, after, out, run.operators, iterations(),
                      o.millis)


def run_dto_of(run_id, at, kind, summary, before, after, changes, operators, iters, millis):
    # ScheduleRunDto
    return {"id": run_id, "at": at, "kind": kind, "summary": summary, "before": before, "after": after,
            "changes": changes, "operators": operators, "iterations": iters, "millis": millis}


def change_dto(row, names):
    # ChangeDto
    return {"jobId": row.job_id, "jobTitle": row.job_title, "fromTech": _name(names, row.from_tech),
            "toTech": _name(names, row.to_tech), "fromStart": row.from_start, "toStart": row.to_start,
            "reason": row.reason}


def _name(names, tech_id):
    if not tech_id:
        return tech_id
    return names.get(tech_id, tech_id)


def _names(s):
    return {t.id: t.name for t in s.scalars(select(Technician)).all()}


def run_dto(s, run):
    names = _names(s)
    rows = s.scalars(select(ScheduleChange).where(ScheduleChange.run_id == run.id)).all()
    rows = sorted(rows, key=lambda r: _change_order(r.id))
    return run_dto_of(run.id, run.ran_at, run.kind, run.summary, decode(run.before_kpis), decode(run.after_kpis),
                      [change_dto(r, names) for r in rows], run.operators, run.iterations, run.millis)


def _change_order(row_id):
    at = row_id.rfind(":")
    try:
        return int(row_id[at + 1:])
    except ValueError:
        return 0


def history(s, limit):
    runs = s.scalars(select(ScheduleRun).order_by(ScheduleRun.ran_at.desc()).limit(max(0, limit))).all()
    return [run_dto(s, run) for run in runs]


def publish(s, body):
    """Runs ``body`` under the planner's lock and commits it; then tells the
    board and the technicians whose day changed. What the request changed before
    is stored first: the plan may need a row that it holds, and would wait for
    it while the request waits for the plan's lock, which no database sees."""
    from fieldline.field import notices
    from fieldline.live import live_hub
    s.commit()
    with _lock:
        run = body()
        s.commit()
    if run is not None and run.get("id") is not None:
        live_hub.schedule_changed(run["id"], run["summary"])
        notices.schedule_changed(s, run)
    return run


def optimize(s, actor):
    def body():
        o = plan(s, True, iterations())
        return write(s, o, OPTIMIZE, summarize(o, "Optimized the next %d days" % HORIZON_DAYS), actor)
    return publish(s, body)


def repair(s, kind, headline, actor):
    def body():
        s.flush()
        o = plan(s, False, max(200, iterations() // 3))
        return write(s, o, kind, summarize(o, headline), actor)
    return publish(s, body)


def absence(s, wanted, actor):
    if wanted is None or not isinstance(wanted.get("techId"), str):
        raise Status(400, "Who is out?")

    def body():
        from fieldline.field import crew
        tech = s.get(Technician, wanted["techId"])
        if tech is None:
            raise Status(404, "No such technician")
        reason = wanted.get("reason")
        start = number(wanted, "start")
        end = number(wanted, "end")
        crew.add_time_off(s, tech.id, start, end, reason if isinstance(reason, str) else None, catalog.APPROVED)
        h = horizon()
        o = plan(s, False, max(300, iterations() // 2))
        head = tech.name + " out " + h.label(start) + " to " + h.label(end)
        return write(s, o, ABSENCE, summarize(o, head), actor)
    return publish(s, body)


def decide(s, off_id, approve, actor):
    def body():
        off = s.get(TimeOff, off_id)
        if off is None:
            raise Status(404, "No such request")
        if off.status != catalog.PENDING:
            raise Status(409, "That request was already answered")
        tech = s.get(Technician, off.tech_id)
        name = off.tech_id if tech is None else tech.name
        h = horizon()
        if not approve:
            off.status = catalog.DECLINED
            s.flush()
            return run_dto_of(None, clock.wall(), TIME_OFF, "Declined " + name + "'s time off", None, None, [], "",
                              0, 0)
        off.status = catalog.APPROVED
        s.flush()
        o = plan(s, False, max(300, iterations() // 2))
        return write(s, o, TIME_OFF, summarize(o, "Approved " + name + "'s time off from " + h.label(off.start_at)),
                     actor)
    return publish(s, body)


def move(s, wanted, actor):
    """A ``Validation`` dict: ok, message, warnings, run."""
    if wanted is None or not isinstance(wanted.get("jobId"), str) or not isinstance(wanted.get("techId"), str):
        raise Status(400, "Which job, and to whom?")
    out = []

    def body():
        out.append(_move_now(s, wanted, actor))
        return out[0]["run"]

    run = publish(s, body)
    out[0]["run"] = run
    return out[0]


def _move_now(s, wanted, actor):
    v = {"ok": False, "message": None, "warnings": [], "run": None}
    job = s.get(Job, wanted["jobId"])
    tech = s.get(Technician, wanted["techId"])
    if job is None or tech is None:
        raise Status(404, "No such job or technician")
    start = number(wanted, "start")
    apply = wanted.get("apply") is True
    h = horizon()
    hard = hard_rule(s, job, tech, start, h)
    if hard is not None:
        v["message"] = hard
        return v
    o = solve(s, Pin(job.id, tech.id, start), False, max(200, iterations() // 4) if apply else 150)
    if apply and _outdated(s, o):
        return _move_now(s, wanted, actor)
    placed = o.after.visit_of(job.id)
    want = h.minute(start)
    if placed is None or placed.tech_id != tech.id or abs(placed.start - want) > 1:
        v["message"] = tech.name + " cannot reach " + job.title + " by " + h.time(start) + " after the job before it"
        return v
    v["ok"] = True
    names = {t.id: t.name for t in o.model.techs.values()}
    for c in o.changes:
        if c.job_id == job.id:
            continue
        other = o.model.jobs.get(c.job_id)
        title = c.job_id if other is None else other.title
        if c.to_tech is None:
            v["warnings"].append(title + " no longer fits anyone's day")
        elif c.from_tech is not None and c.from_tech != c.to_tech:
            v["warnings"].append(title + " moves from " + str(names.get(c.from_tech)) + " to "
                                 + str(names.get(c.to_tech)))
        else:
            v["warnings"].append(title + " shifts to " + h.time(h.millis(c.to_start)))
    count = len(v["warnings"])
    v["message"] = "Fits without moving anything else" if count == 0 else \
        "Fits; %d other job%s adjust" % (count, "" if count == 1 else "s")
    if apply:
        v["run"] = write(s, o, MOVE, job.title + " to " + tech.name + " at " + h.label(start)
                         + ("" if count == 0 else "; " + v["message"]), actor)
    return v


def unfit(job, tech, start):
    """Why this technician cannot do the job at any time that day, or None: a
    skill or a certificate they lack, or the customer's wish."""
    need = catalog.mask(job.skills)
    missing = need & ~catalog.mask(tech.skills)
    if missing != 0:
        return tech.name + " is not certified for " + catalog.names(missing)[0]
    for x in catalog.split(job.excluded_techs):
        if x == tech.id:
            return "The customer has asked not to have " + tech.name + " on site"
    for req in catalog.certifications(job.certifications):
        held = None
        for has in catalog.certifications(tech.certifications):
            if has[0] == req[0]:
                held = has[1]
        if held is None:
            return tech.name + " has no " + catalog.label(req[0]) + " certificate"
        if lapsed_by(held, start):
            return tech.name + "'s " + catalog.label(req[0]) + " certificate lapses on " + held
    return None


def hard_rule(s, job, tech, start, h):
    if not catalog.is_open(job.status):
        return "That job is closed"
    if catalog.is_held(job.status):
        return "That job is on hold; release it on the intake board first"
    if catalog.is_under_way(job.status):
        theirs = s.get(Technician, job.tech_id)
        return "That job has started; it stays with " + ("its technician" if theirs is None else theirs.name)
    cannot = unfit(job, tech, start)
    if cannot is not None:
        return cannot
    end = start + job.duration_minutes * 60000
    if start < job.window_start or end > job.window_end:
        return "Outside the customer's window, " + h.label(job.window_start) + " to " + h.time(job.window_end)
    if start < clock.wall() - 60000:
        return "That time has passed"
    for off in time_off_overlapping(s, start, end):
        if off.tech_id == tech.id and off.status == catalog.APPROVED:
            return tech.name + " is off then: " + off.reason
    frm = h.minute(start)
    to = h.minute(end)
    inside = False
    for w in s.scalars(select(WorkWindow).where(WorkWindow.tech_id == tech.id)
                       .order_by(WorkWindow.weekday, WorkWindow.start_minute)).all():
        for d in range(h.days()):
            if w.weekday == h.weekday(d) and frm >= h.at(d, w.start_minute) and to <= h.at(d, w.end_minute):
                inside = True
    if not inside:
        return tech.name + " does not work then"
    return None


def summarize(o, headline):
    moved = 0
    dropped = 0
    added = 0
    for c in o.changes:
        if c.to_tech is None:
            dropped += 1
        elif c.from_tech is None:
            added += 1
        else:
            moved += 1
    out = headline + ": "
    if not o.changes:
        out += "no changes needed"
    else:
        parts = []
        for count, what in ((added, "scheduled"), (moved, "moved"), (dropped, "left unassigned")):
            if count:
                parts.append("%d %s %s" % (count, "job" if count == 1 else "jobs", what))
        out += ", ".join(parts)
    saved = o.before.drive_minutes - o.after.drive_minutes
    if saved > 0:
        out += ", %d min less driving" % saved
    return out
