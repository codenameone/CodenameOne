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
"""``WorkforceSettingsTest``: rush hours and clock rules, pay rates, the
clock and the timesheets it fills, and the board's planned breaks."""
from api import ADMIN, DEMO_PASSWORD, DISPATCHER, get, ok, post, technician, token

from sqlalchemy import select

from fieldline import clock, db
from fieldline.domain import TimeEntry
from fieldline.field import crew, planner, timekeeping

HOUR = 3600000


def _admin(client):
    return token(client, ADMIN, DEMO_PASSWORD)


def _policy(am_from, am_to, pct, rounding):
    return {"breakMinutes": 30, "breakAfterMinutes": 180, "breakBeforeMinutes": 300, "strictTerritories": False,
            "travelWeight": 10, "overtimeWeight": 15, "latenessWeight": 30, "continuityWeight": 300,
            "balanceWeight": 40, "territoryWeight": 400, "urgentSlaHours": 4, "routineSlaHours": 72,
            "rushAmFrom": am_from, "rushAmTo": am_to, "rushPmFrom": 960, "rushPmTo": 1110, "rushExtraPct": pct,
            "timeRoundingMinutes": rounding, "autoClockOutHours": 12}


def _tech_id(username):
    s = db.session()
    try:
        return crew.of(s, username).id
    finally:
        s.close()


def _insert(entries):
    s = db.session()
    try:
        for e in entries:
            s.add(e)
        s.commit()
    finally:
        s.close()


def _row(sheet, tech_id):
    for row in sheet["rows"]:
        if row["techId"] == tech_id:
            return row
    return None


def test_rush_hours_and_clock_rules_are_validated(client):
    admin = _admin(client)
    p = ok(get(client, "/api/admin/policy", token=admin))
    assert p["rushExtraPct"] == 25 and p["rushAmFrom"] == 420 and p["timeRoundingMinutes"] == 15
    # A rush hour that ends before it starts, traffic that triples a drive,
    # and a rounding that does not divide an hour.
    assert post(client, "/api/admin/policy", token=admin, body=_policy(570, 420, 25, 15)).status_code == 400
    assert post(client, "/api/admin/policy", token=admin, body=_policy(420, 570, 250, 15)).status_code == 400
    assert post(client, "/api/admin/policy", token=admin, body=_policy(420, 570, 25, 7)).status_code == 400
    assert ok(post(client, "/api/admin/policy", token=admin, body=_policy(420, 570, 25, 15)))["rushAmTo"] == 570


def test_rates_are_added_assigned_and_only_removed_when_unused(client):
    admin = _admin(client)
    assert len(ok(get(client, "/api/admin/rates", token=admin))) == 3
    assert post(client, "/api/admin/rates", token=admin, body={
        "name": "Bad", "hourlyCents": 3000, "overtimePct": 50, "weekendPct": 200,
        "calloutCents": 0}).status_code == 400
    after = ok(post(client, "/api/admin/rates", token=admin, body={
        "name": "Night crew", "hourlyCents": 4800, "overtimePct": 175, "weekendPct": 200, "calloutCents": 9000}))
    assert len(after) == 4
    rate_id = [r["id"] for r in after if r["name"] == "Night crew"][0]
    tech = _tech_id(technician("nightshift"))

    def assign(rate):
        return post(client, "/api/admin/technicians", token=admin, body={
            "id": tech, "skills": ["HVAC"], "maxDriveMinutes": 90, "regularMinutesPerWeek": 2400,
            "maxMinutesPerWeek": 2700, "active": True, "rateId": rate})

    assert assign("nope").status_code == 400
    assert ok(assign(rate_id))["rateId"] == rate_id
    # Someone is paid at it now, so it stays.
    assert post(client, "/api/admin/rates", token=admin, body={"id": rate_id, "name": ""}).status_code == 409
    assert assign("rate-standard").status_code == 200
    assert len(ok(post(client, "/api/admin/rates", token=admin, body={"id": rate_id, "name": ""}))) == 3


def test_clocking_in_and_out_fills_the_timesheet(client):
    username = technician("clocker")
    clocked = ok(post(client, "/api/my/clock", username, {"in": True}))
    assert clocked["clockedInAt"] > 0
    # Clocking in twice keeps the shift already open.
    assert ok(post(client, "/api/my/clock", username, {"in": True}))["clockedInAt"] == clocked["clockedInAt"]
    assert ok(post(client, "/api/my/clock", username, {"in": False}))["clockedInAt"] == 0
    sheet = ok(get(client, "/api/admin/timesheets?week=0", token=_admin(client)))
    row = _row(sheet, _tech_id(username))
    assert row is not None
    assert row["entries"][0]["kind"] == "SHIFT"


def _entry(tech, name, kind, start):
    return TimeEntry(id="te" + name, tech_id=tech, kind=kind, job_id="", start_at=start, end_at=0)


def _ends(client, username, tech):
    """The start of the open shift, and when each entry ended. Asking for the
    first also ends what was forgotten."""
    at = ok(get(client, "/api/my/day", username))["clockedInAt"]
    return at, _stored_ends(tech)


def _stored_ends(tech):
    s = db.session()
    try:
        return {e.id[2:]: e.end_at for e in s.scalars(select(TimeEntry).where(TimeEntry.tech_id == tech)).all()}
    finally:
        s.close()


def _limit():
    s = db.session()
    try:
        return planner.policy(s).auto_clock_out_hours * HOUR
    finally:
        s.close()


def test_work_ends_with_the_shift_it_began_in(client):
    username = technician("longday")
    tech = _tech_id(username)
    limit = _limit()
    first = clock.wall() - limit - HOUR
    second = first + limit - 2 * HOUR
    _insert([_entry(tech, "a", "SHIFT", first), _entry(tech, "b", "JOB", first + HOUR),
             _entry(tech, "c", "SHIFT", second), _entry(tech, "d", "JOB", second + HOUR // 2)])
    assert _ends(client, username, tech) == (second, {"a": first + limit, "b": first + limit, "c": 0, "d": 0})


def test_forgotten_shifts_end_their_own_work(client):
    username = technician("forgetful")
    tech = _tech_id(username)
    limit = _limit()
    first = clock.wall() - 64 * HOUR
    second = first + limit - 2 * HOUR
    _insert([_entry(tech, "a", "SHIFT", first), _entry(tech, "b", "JOB", first + HOUR),
             _entry(tech, "c", "SHIFT", second), _entry(tech, "d", "JOB", second + HOUR // 2)])
    assert _ends(client, username, tech) == (0, {"a": first + limit, "b": first + limit, "c": second + limit,
                                                 "d": second + limit})


def test_a_job_finished_long_afterwards_ends_with_its_shift(client):
    username = technician("afterwards")
    tech = _tech_id(username)
    start = clock.wall() - 64 * HOUR
    _insert([_entry(tech, "a", "SHIFT", start), _entry(tech, "b", "JOB", start)])
    s = db.session()
    try:
        timekeeping.job_status(s, tech, "j", "COMPLETED")
        s.commit()
    finally:
        s.close()
    ends = {"a": start + _limit(), "b": start + _limit()}
    assert _stored_ends(tech) == ends
    assert _ends(client, username, tech) == (0, ends)


def test_of_two_shifts_of_one_minute_the_same_stays(client):
    username = technician("sameminute")
    tech = _tech_id(username)
    start = clock.wall() - HOUR
    _insert([_entry(tech, "z", "SHIFT", start), _entry(tech, "a", "SHIFT", start)])
    assert _ends(client, username, tech) == (start, {"a": 0, "z": start})


def test_two_shifts_opened_together_are_counted_once(client):
    username = technician("doubletap")
    tech = _tech_id(username)
    start = clock.wall() - 2 * 3600000
    _insert([TimeEntry(id="tedouble%d" % i, tech_id=tech, kind="SHIFT", job_id="", start_at=start + i * 60000,
                       end_at=0) for i in range(2)])
    # The week the shifts start in, which just after midnight on a Monday is
    # last week.
    sheet = ok(get(client, "/api/admin/timesheets?week=%d" % start, token=_admin(client)))
    row = _row(sheet, tech)
    if row is not None:
        assert 119 <= row["shiftMinutes"] <= 121, "counted once, not twice: %d" % row["shiftMinutes"]
    # Reading the clock closes the later duplicate.
    assert ok(get(client, "/api/my/day", username))["clockedInAt"] == start
    s = db.session()
    try:
        open_shifts = sum(1 for e in timekeeping._open_entries(s, tech) if e.kind == "SHIFT")
    finally:
        s.close()
    assert open_shifts == 1


def test_overlapping_shifts_owe_the_break_of_the_whole_span(client):
    # Neither piece alone runs past the default 180 minutes, together they
    # run four hours: one break is owed, not none.
    username = technician("overlap")
    tech = _tech_id(username)
    # Last Wednesday at 08:00, so the shift is closed and inside one week
    # whatever the time the test runs.
    base = timekeeping.week_start(0) - 5 * 86400000 + 8 * 3600000
    spans = [(base, base + 110 * 60000), (base + 100 * 60000, base + 240 * 60000)]
    _insert([TimeEntry(id="teoverlap%d" % i, tech_id=tech, kind="SHIFT", job_id="", start_at=a, end_at=b)
             for i, (a, b) in enumerate(spans)])
    sheet = ok(get(client, "/api/admin/timesheets?week=%d" % base, token=_admin(client)))
    row = _row(sheet, tech)
    assert row is not None
    assert 239 <= row["shiftMinutes"] <= 241, "merged span: %d" % row["shiftMinutes"]
    assert row["breakMinutes"] == 30


def test_last_weeks_timesheet_is_costed_with_overtime(client):
    last_week = clock.wall() - 7 * 24 * 3600000
    sheet = ok(get(client, "/api/admin/timesheets?week=%d" % last_week, token=_admin(client)))
    assert sheet["totalCostCents"] > 0
    overtime = sum(r["overtimeMinutes"] for r in sheet["rows"])
    shifts = sum(r["shiftMinutes"] for r in sheet["rows"])
    assert shifts > 12 * 5 * 7 * 60, "every technician worked the week: %d" % shifts
    assert overtime > 0


def test_the_board_carries_the_planned_breaks(client):
    dispatcher = token(client, DISPATCHER, DEMO_PASSWORD)
    board = ok(get(client, "/api/dispatch/board?day=0&days=7", token=dispatcher))
    assert "techId" in board["breaks"][0]
    assert ok(get(client, "/api/dispatch/staffing?days=7", token=dispatcher))["plannedCostCents"] > 0
