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
"""``FieldTest``: the planned week, a job from the road to a signed record,
the board's rules, intake, absences and the assistant without a model."""
from api import DISPATCHER, SECOND_TECHNICIAN, TECHNICIAN, get, ok, post, put

from fieldline import clock

PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="


def _board(client):
    return ok(get(client, "/api/dispatch/board?day=0&days=5", DISPATCHER))


def _job_of(client, tech_id, kind):
    found = None
    for job in _board(client)["jobs"]:
        if job["techId"] == tech_id and job["status"] == "SCHEDULED":
            if job["kind"] == kind:
                return job
            if found is None:
                found = job
    assert found is not None, "the plan gave " + tech_id + " no work"
    return found


def _find(client, job_id):
    for job in _board(client)["jobs"]:
        if job["id"] == job_id:
            return job
    raise AssertionError("no job " + job_id)


def test_the_demo_week_is_planned(client):
    board = _board(client)
    jobs = board["jobs"]
    assert len(jobs) >= 60, "jobs: %d" % len(jobs)
    assigned = sum(1 for j in jobs if len(j["techId"]) > 0)
    # A handful may not fit anyone's week; most must.
    assert assigned * 10 >= len(jobs) * 8, "%d of %d" % (assigned, len(jobs))
    assert board["kpis"] is not None
    assert board["lastRun"] is not None


def test_a_job_is_taken_from_the_road_to_a_signed_record(client):
    me = SECOND_TECHNICIAN
    job = _job_of(client, "t102", "INSPECTION")
    path = "/api/jobs/" + job["id"]
    assert ok(post(client, path + "/status", me, {"status": "EN_ROUTE", "lat": 0, "lng": 0}))["status"] == "EN_ROUTE"
    # Never backwards.
    assert post(client, path + "/status", me, {"status": "SCHEDULED", "lat": 0, "lng": 0}).status_code == 409
    # Checked in a long way from the site: allowed, and noted.
    assert ok(post(client, path + "/status", me, {"status": "ON_SITE", "lat": 45.0, "lng": -122.0}))["status"] \
        == "ON_SITE"
    # The board says whose it is by name.
    moved = ok(post(client, "/api/dispatch/move", DISPATCHER, {"jobId": job["id"], "techId": "t101",
                                                               "start": clock.wall(), "apply": False}))
    assert "it stays with " in moved["message"] and "t102" not in moved["message"], moved
    # Somebody else's job is not theirs to see.
    assert get(client, path, TECHNICIAN).status_code == 403
    # Not done until every line is answered.
    assert post(client, path + "/status", me, {"status": "COMPLETED", "lat": 0, "lng": 0}).status_code == 409
    checks = ok(get(client, path, me))["checklist"]
    assert checks
    # Nor signed: the record is closed with that, and could never be finished.
    early = post(client, path + "/signature", me, {"signerName": "Chris Customer", "png": PIXEL + PIXEL,
                                                   "lat": 45.5, "lng": -122.6})
    assert early.status_code == 409
    answers = {"checklist": [{"index": i, "label": "", "result": "FAIL" if i == 1 else "PASS",
                              "note": "Worn, replace next visit" if i == 1 else ""} for i in range(len(checks))],
               "notes": "All good apart from one item."}
    assert ok(put(client, path + "/checklist", me, answers))["checklist"][1]["result"] == "FAIL"

    # A photo, and what the assistant makes of it.
    photo = ok(post(client, path + "/photos", me, {"data": PIXEL, "mime": "image/png",
                                                   "note": "Corrosion on the fitting"}))
    assert photo["diagnosis"] is not None
    assert len(photo["diagnosis"]["issue"]) > 0
    assert len(ok(post(client, path + "/report", me))["summary"]) > 0

    signed = ok(post(client, path + "/signature", me, {"signerName": "Chris Customer", "png": PIXEL + PIXEL,
                                                       "lat": 45.5, "lng": -122.6}))
    assert len(signed["reportHash"]) == 64
    read = ok(get(client, path + "/signature", me))
    assert read["verified"] is True and read["signerName"] == "Chris Customer"
    # The signed record is closed.
    assert put(client, path + "/checklist", me, answers).status_code == 409
    assert ok(post(client, path + "/status", me, {"status": "COMPLETED", "lat": 0, "lng": 0}))["status"] \
        == "COMPLETED"


def test_a_drag_is_checked_against_the_rules(client):
    # Priya climbs elevators; Luis does plumbing and gas.
    job = _job_of(client, "t103", "MAINTENANCE")
    answer = ok(post(client, "/api/dispatch/move", DISPATCHER,
                     {"jobId": job["id"], "techId": "t104", "start": job["plannedStart"], "apply": False}))
    if "PLUMBING" not in job["skills"] and "GAS" not in job["skills"]:
        assert answer["ok"] is False
        assert len(answer["message"]) > 0
    # Technicians do not plan.
    assert post(client, "/api/dispatch/move", TECHNICIAN, {}).status_code == 403


def test_a_held_job_stays_off_the_plan_until_released(client):
    job = _job_of(client, "t106", "REPAIR")
    job_id = job["id"]
    path = "/api/dispatch/jobs/" + job_id + "/intake"
    # Technicians do not run intake.
    assert post(client, path, TECHNICIAN, {"status": "BLOCKED"}).status_code == 403
    # Holding a scheduled job takes it off its technician's route.
    held = ok(post(client, path, DISPATCHER, {"status": "AWAITING_PARTS"}))
    assert held["status"] == "AWAITING_PARTS"
    assert held["techId"] == ""
    # Intake never schedules, and a scheduled job is not released here.
    assert post(client, path, DISPATCHER, {"status": "SCHEDULED"}).status_code == 409
    # The planner leaves it alone and the board refuses to place it.
    ok(post(client, "/api/dispatch/optimize", DISPATCHER))
    after = _find(client, job_id)
    assert after["status"] == "AWAITING_PARTS"
    assert after["techId"] == ""
    answer = ok(post(client, "/api/dispatch/move", DISPATCHER,
                     {"jobId": job_id, "techId": "t106", "start": job["plannedStart"], "apply": True}))
    assert answer["ok"] is False
    # Released, it waits unassigned for the board.
    released = ok(post(client, path, DISPATCHER, {"status": "UNASSIGNED"}))
    assert released["status"] == "UNASSIGNED"
    assert released["techId"] == ""


def test_an_absence_is_covered_by_the_rest_of_the_crew(client):
    board = _board(client)
    start = board["dayStart"]
    end = start + board["days"] * 24 * 3600 * 1000
    run = ok(post(client, "/api/dispatch/absence", DISPATCHER,
                  {"techId": "t108", "start": start, "end": end, "reason": "Sick"}))
    assert run["id"] is not None
    for job in _board(client)["jobs"]:
        if job["status"] == "SCHEDULED":
            assert job["techId"] != "t108", "still on t108: " + job["id"]


def test_the_assistant_answers_without_a_model(client):
    reply = ok(post(client, "/api/assistant", TECHNICIAN,
                    {"message": "The boiler shows a lockout, what should I check?", "history": []}))
    assert reply["source"] == "demo"
    assert len(reply["reply"]) > 20, reply["reply"]


def test_who_a_sentence_names_and_when_a_time_is():
    # Of the names in it the first; and hours are what the clocks show.
    from types import SimpleNamespace as Row
    from datetime import date
    from zoneinfo import ZoneInfo

    import pytest

    from fieldline.ai import assistant
    from fieldline.ai import words as w
    from fieldline.field import planner
    from fieldline.field.horizon import Horizon
    from fieldline.web import Status

    crew = [Row(id="t1", name="Dana Okafor"), Row(id="t2", name="Priya Raman"), Row(id="t3", name="Sam Lee"),
            Row(id="t4", name="Sam Leeson")]
    before = planner.active_technicians
    planner.active_technicians = lambda s: crew
    try:
        assert assistant.mentioned(None, w.fold("Dana is out tomorrow, Priya Raman covers")).id == "t1"
        assert assistant.mentioned(None, w.fold("Sam Leeson is out, give Dana the jobs")).id == "t4"
        assert assistant.mentioned(None, w.fold("Nobody is out")) is None
        with pytest.raises(Status):
            assistant.mentioned(None, w.fold("Sam is out"))
        # The plan of the one who is out changes, not of whoever is named first.
        for said in ("Have Priya cover for Dana, who is out tomorrow", "Dana is sick, Priya Raman covers",
                     "Mark Dana off", "t1 is out", "Dana (t1) is out"):
            assert assistant.absent(None, w.fold(said)).id == "t1", said
        for said in ("Dana and Priya are out", "Sam is out tomorrow, Sam Lee covers", "Sick: Dana. Priya covers"):
            with pytest.raises(Status):
                assistant.absent(None, w.fold(said))
        for said in ("Nobody is out", "Dana is not out tomorrow", "Dana isn't sick", "Is Dana off tomorrow?",
                     "Dana is back from time off"):
            assert assistant.absent(None, w.fold(said)) is None, said
        crew.append(Row(id="t5", name="Sam Lee Moss"))
        crew.append(Row(id="t6", name="Sam Lee"))
        assert assistant.absent(None, w.fold("Sam Lee Moss is out")).id == "t5"
        assert assistant.absent(None, w.fold("Sam Lee (t6) is out")).id == "t6"
        del crew[4:]
        session = Row(get=lambda kind, key: None)
        assert assistant.technician(session, "sam lee").id == "t3"
        with pytest.raises(Status):
            assistant.technician(session, "Sam")
    finally:
        planner.active_technicians = before
    for wrong in ("25:00", "24:00", "9:75", "-1:30", "9", None):
        with pytest.raises(Status):
            assistant.at(0, wrong)
    for first in (date(2027, 3, 13), date(2026, 10, 31)):
        h = Horizon(ZoneInfo("America/Los_Angeles"), first, 3)
        for day in range(3):
            assert h.time(h.millis(h.at(day, 8 * 60))) == "08:00"
            assert h.millis(h.at(day, 1440)) == h.day_start(day + 1)
            # A day has 23 or 25 hours then, and its last one is still its own.
            assert h.day(h.day_start(day)) == h.day(h.day_start(day + 1) - 1) == day
        assert (h.day(0), h.day(h.end() + 86400000)) == (0, 2)
