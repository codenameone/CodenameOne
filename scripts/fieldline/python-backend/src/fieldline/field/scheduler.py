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
"""The shared scheduler (``fieldline-shared``, Java) and the Python values
the planner reads out of it: visits, breaks, reasons and changes become
plain tuples-with-names here, so nothing past this module holds a Java
string or list."""
from java.com.codenameone.examples.fieldline.scheduler import (GeoTravel, Job, Plan, Problem, Reoptimizer, Solver,
                                                               Technician, Weights)
from java.java.util import ArrayList

NEVER = 2147483647


def java_list(items):
    out = ArrayList()
    for item in items:
        out.add(item)
    return out


def _s(value):
    return None if value is None else str(value)


class Visit:
    def __init__(self, v):
        self.job_id = str(v.jobId)
        self.tech_id = str(v.techId)
        self.start = int(v.start)
        self.end = int(v.end)
        self.travel_before = int(v.travelBefore)
        self.sequence = int(v.sequence)


class Break:
    def __init__(self, b):
        self.tech_id = str(b.techId)
        self.start = int(b.start)
        self.end = int(b.end)


class Reason:
    def __init__(self, r):
        self.job_id = str(r.jobId)
        self.code = str(r.code)
        self.text = str(r.text)


class Change:
    def __init__(self, c):
        self.job_id = str(c.jobId)
        self.from_tech = _s(c.fromTech)
        self.to_tech = _s(c.toTech)
        self.from_start = int(c.fromStart)
        self.to_start = int(c.toStart)
        self.reason = _s(c.reason)


class PlanView:
    """A ``Plan``, read once; ``java`` is the plan itself, for the calls that
    take it back (a re-plan from it, a comparison)."""

    def __init__(self, plan):
        self.java = plan
        self.visits = [Visit(v) for v in plan.getVisits()]
        self.unassigned = [str(u) for u in plan.getUnassigned()]
        self.cost = int(plan.getCost())
        self.drive_minutes = int(plan.getDriveMinutes())
        self.overtime_minutes = int(plan.getOvertimeMinutes())
        self.breaks = [Break(b) for b in plan.getBreaks()]
        self.reasons = [Reason(r) for r in plan.getReasons()]
        self.late_jobs = int(plan.getLateJobs())
        self._by_job = {}
        for v in self.visits:
            self._by_job[v.job_id] = v

    def visit_of(self, job_id):
        return self._by_job.get(job_id)


def weights(travel, overtime, lateness, continuity, balance, out_of_territory, strict):
    w = Weights()
    w.travel = travel
    w.overtime = overtime
    w.lateness = lateness
    w.continuity = continuity
    w.balance = balance
    w.outOfTerritory = out_of_territory
    w.strictTerritories = strict
    return w


def travel(cos_lat_permille):
    return GeoTravel(cos_lat_permille, 1300, 38, 6)


def technician(tech_id, name, skills, home_lat, home_lng, regular, most, max_drive, max_jobs, max_shift,
               territories, lunch, certifications, available, time_off):
    """``lunch`` is (minutes, after, before) or None; ``certifications``
    (index, until) pairs; ``available`` and ``time_off`` (start, end)."""
    b = Technician.builder(tech_id).name(name).skills(skills).home(home_lat, home_lng).hours(regular, most) \
        .maxDrivePerShift(max_drive).maxJobsPerShift(max_jobs).maxShiftMinutes(max_shift).territories(territories)
    if lunch is not None:
        b.lunch(lunch[0], lunch[1], lunch[2])
    for index, until in certifications:
        b.certification(index, until)
    for start, end in available:
        b.available(start, end)
    for start, end in time_off:
        b.timeOff(start, end)
    return b.build()


def job(job_id, lat, lng, duration, skills, priority, earliest, latest, certifications, zone, due, excluded, after,
        pinned):
    """``pinned`` is (techId, start) or None."""
    b = Job.builder(job_id).at(lat, lng).duration(duration).skills(skills).priority(priority) \
        .window(earliest, latest).certifications(certifications).zone(zone).due(due)
    for x in excluded:
        b.exclude(x)
    if after:
        b.after(after)
    if pinned is not None:
        b.pinned(pinned[0], pinned[1])
    return b.build()


def problem(techs, jobs, travel_model, w, day_starts, rush):
    """``jobs`` a Java list; ``day_starts`` a list of minutes or None;
    ``rush`` (pct, amFrom, amTo, pmFrom, pmTo) or None."""
    p = Problem(java_list(techs), jobs, travel_model, w)
    if day_starts is not None:
        p.dayStarts(day_starts)
    if rush is not None:
        p = p.rushHours(rush[0], [rush[1], rush[2], rush[3], rush[4]])
    return p


def published(visits):
    """A ``Plan`` of the visits already on the board: (jobId, techId,
    start, end, travelBefore, sequence)."""
    return Plan.published(java_list([Plan.Visit(v[0], v[1], v[2], v[3], v[4], v[5]) for v in visits]))


def evaluate(p, previous):
    return PlanView(Reoptimizer.evaluate(p, previous))


def carry_over(jobs, previous, now):
    return Reoptimizer.carryOver(jobs, previous, now)


def replan(p, previous, seed, iterations):
    r = Reoptimizer.replan(p, previous, seed, iterations)
    return PlanView(r.plan), [Change(c) for c in r.changes]


def from_scratch(p, seed, iterations):
    """A plan solved from nothing, and the solver's operator report."""
    solver = Solver(p, seed).iterations(iterations)
    plan = solver.solve().toPlan()
    return PlanView(plan), str(solver.operatorReport())


def compare(p, before, after):
    return [Change(c) for c in Reoptimizer.compare(p, before.java if isinstance(before, PlanView) else before,
                                                    after.java)]
