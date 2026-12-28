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
import base64
import threading
from datetime import datetime

import pytest

from api import DISPATCHER, SECOND_TECHNICIAN, TECHNICIAN, get, ok, post, put

from sqlalchemy import func, select
from sqlalchemy.exc import OperationalError

from fieldline import clock, db, ids
from fieldline.account import demo_accounts
from fieldline.domain import Job, ScheduleRun, Signature, Technician
from fieldline.field import catalog, horizon, jobs, notices, planner
from fieldline.web import Status

PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
# The same padded with zeros, since no real signature is as small.
DRAWING = base64.b64encode(base64.b64decode(PIXEL).ljust(200, b"\0")).decode("ascii")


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
    early = post(client, path + "/signature", me, {"signerName": "Chris Customer", "png": DRAWING,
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

    signed = ok(post(client, path + "/signature", me, {"signerName": "Chris Customer", "png": DRAWING,
                                                       "lat": 45.5, "lng": -122.6}))
    assert len(signed["reportHash"]) == 64
    read = ok(get(client, path + "/signature", me))
    assert read["verified"] is True and read["signerName"] == "Chris Customer"
    # The signed record is closed.
    assert put(client, path + "/checklist", me, answers).status_code == 409
    assert ok(post(client, path + "/status", me, {"status": "COMPLETED", "lat": 0, "lng": 0}))["status"] \
        == "COMPLETED"


def _on_site(client, kind="REPAIR", answer=True):
    """The path of a job whose technician is there, its checklist answered."""
    path = "/api/jobs/" + _job_of(client, "t102", kind)["id"]
    ok(post(client, path + "/status", SECOND_TECHNICIAN, {"status": "ON_SITE", "lat": 0, "lng": 0}))
    if answer:
        checks = ok(get(client, path, SECOND_TECHNICIAN))["checklist"]
        ok(put(client, path + "/checklist", SECOND_TECHNICIAN, {
            "checklist": [{"index": i, "result": "PASS", "note": "n%d" % i} for i in range(len(checks))]}))
    return path


def _sign(client, path, **more):
    return post(client, path + "/signature", SECOND_TECHNICIAN,
                dict({"signerName": "Chris Customer", "png": DRAWING, "lat": 45.5, "lng": -122.6}, **more))


def test_the_notes_are_not_cut_for_the_check_in():
    for before, after in (("", "far"), ("n" * 1996, "n" * 1996 + "\nfar"), ("n" * 1997, "n" * 1997)):
        job = Job(notes=before)
        jobs._note(job, "far")
        assert job.notes == after


def test_a_signature_seals_what_was_shown(client):
    path = _on_site(client)
    ok(post(client, path + "/photos", SECOND_TECHNICIAN, {"data": PIXEL, "mime": "image/png", "note": "Before"}))
    assert "too long" in _sign(client, path, signerName="n" * 121).text
    assert "Who is signing" in _sign(client, path, signerName=" ").text
    # A clef is one character here and two in Java.
    ok(_sign(client, path, signerName="Chris \U0001d11e"))
    job_id = path[len("/api/jobs/"):]

    s = db.session()

    def verified():
        return jobs.signature(s, {"dispatcher": True}, job_id)["verified"]

    try:
        photo = jobs.photos_of(s, job_id)[0]
        check = jobs.checks_of(s, job_id)[0]
        for row, name in ((photo, "data"), (photo, "note"), (check, "label"), (check, "result"), (check, "note")):
            was = getattr(row, name)
            assert verified()
            setattr(row, name, was + "x")
            s.commit()
            assert not verified(), name
            setattr(row, name, was)
            s.commit()
        assert verified()

        # The other edition reads the same record, and so must seal it alike.
        job = s.get(Job, job_id)
        sig = s.get(Signature, job_id)
        assert sig.report_hash == _java_seal(s, job, sig)
        # One that was signed before the seal covered all of that.
        sig.report_hash = ids.sha256(jobs.canonical(s, job, sig))
        s.commit()
        assert verified()
    finally:
        s.close()


def _java_seal(s, job, sig):
    from java.com.codenameone.examples.fieldline.domain import Job as JavaJob, JobCheck, JobPhoto, \
        Signature as JavaSignature, Work
    from java.java.util import ArrayList
    j = JavaJob()
    j.setId(job.id)
    j.setTitle(job.title)
    j.setSiteId(job.site_id)
    j.setTechId(job.tech_id)
    j.setActualStart(job.actual_start)
    j.setNotes(job.notes)
    checks = ArrayList()
    for c in jobs.checks_of(s, job.id):
        k = JobCheck()
        k.setOrdinal(c.ordinal)
        k.setLabel(c.label)
        k.setResult(c.result)
        k.setNote(c.note)
        checks.add(k)
    photos = ArrayList()
    for p in jobs.photos_of(s, job.id):
        k = JobPhoto()
        k.setId(p.id)
        k.setNote(p.note)
        k.setData(p.data)
        photos.add(k)
    k = JavaSignature()
    k.setSignerName(sig.signer_name)
    k.setSignedAt(sig.signed_at)
    k.setLat(sig.lat)
    k.setLng(sig.lng)
    k.setPng(sig.png)
    return Work.seal(j, checks, photos, k)


def test_what_no_record_can_hold_is_refused(client):
    path = _on_site(client)
    for bad in ({"lat": float("nan")}, {"lng": float("inf")}, {"lat": 1e300}, {"lng": -181}, {"lat": 10 ** 400},
                {"signerName": "\ud800x"}):
        assert _sign(client, path, **bad).status_code == 400, bad
    ok(_sign(client, path))


def test_a_plan_is_made_again_when_a_technician_set_out_meanwhile(client, monkeypatch):
    job = _job_of(client, "t102", "REPAIR")
    s = db.session()
    real = planner.solve
    made = []

    def solve(session, *rest):
        out = real(session, *rest)
        if not made:
            # Another session's change, as it is stored: this one has not seen it.
            session.connection().execute(
                Job.__table__.update().where(Job.__table__.c.id == job["id"]).values(status="EN_ROUTE"))
        made.append(1)
        return out

    monkeypatch.setattr(planner, "solve", solve)
    try:
        planner.optimize(s, "test")
    finally:
        s.close()
    assert len(made) == 2
    after = _find(client, job["id"])
    assert (after["status"], after["techId"]) == ("EN_ROUTE", "t102")


def test_a_plan_stands_when_its_notices_fail(client, monkeypatch):
    def broken(s, run_id):
        raise OperationalError("select", {}, Exception("gone"))

    monkeypatch.setattr(notices, "_touched", broken)
    # Something has to have moved for anybody to be told.
    run = ok(post(client, "/api/dispatch/absence", DISPATCHER, {
        "techId": "t102", "start": clock.wall(), "end": clock.wall() + 5 * 86400000, "reason": "SICK"}))
    assert run["changes"]


def test_the_board_says_when_its_first_day_ends(client):
    board = ok(get(client, "/api/dispatch/board", DISPATCHER))
    h = planner.horizon()
    assert (board["dayStart"], board["dayEnd"]) == (h.day_start(0), h.day_start(1))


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


def test_the_assistant_shows_no_more_than_the_job_page(client):
    from fieldline.ai import assistant
    s = db.session()
    try:
        everything = s.scalars(select(Job)).all()
        office = {"dispatcher": True}
        nobody = {"dispatcher": False, "techId": ""}
        for job in everything:
            assert job.title in assistant.job_details(s, office, job.id)
            with pytest.raises(Status) as refused:
                assistant.job_details(s, nobody, job.id)
            assert refused.value.code == 403
            assert assistant.about_job(s, nobody, job.id) == "" and assistant.asset_of(s, nobody, job.id) is None
            checks = jobs.checks_of(s, job.id)
            assert all(c.label in assistant.job_details(s, office, job.id) for c in checks)
            for unwanted in catalog.split(job.excluded_techs):
                assert "(" + unwanted + ")" not in assistant.substitutes(s, job.id)
        assert any(job.excluded_techs for job in everything)
        h = planner.horizon()
        for day in range(3):
            listed = assistant.list_jobs(s, day, "")
            for job in planner.jobs_in_span(s, h.day_start(day), h.day_start(day + 1)):
                then = job.planned_start <= 0 or h.day_start(day) <= job.planned_start < h.day_start(day + 1)
                assert (job.id + " | " in listed) == then
        # Further than Python counts, as a model may ask.
        assert assistant.list_jobs(s, 4000000, "") == "No jobs."
        assert assistant.list_jobs(s, -4000000, "") == "No jobs."
    finally:
        s.close()


def test_what_the_model_did_is_told_when_it_fails(client, monkeypatch):
    from fieldline.ai import assistant, claude_client
    office = {"dispatcher": True, "username": "x", "displayName": "X"}
    asked = {"message": "Go on", "history": [{"role": "user", "text": "y" * 9000}, {"role": "assistant", "text": "z"}]}
    sent = []

    class Model:
        def is_live(self):
            return True

        def model_name(self):
            return "test"

        def message(self, body):
            sent.append(len(body["messages"][0]["content"]))
            answer = answers.pop(0)
            if isinstance(answer, Exception):
                raise answer
            return answer

    def optimize(s, user, name, given, turn):
        turn.actions.append("Optimized")
        return "ok"

    step = {"stop_reason": "tool_use", "content": [{"type": "tool_use", "id": "1", "name": "optimize", "input": {}}]}
    empty = {"stop_reason": "max_tokens", "content": []}
    monkeypatch.setattr(claude_client, "client", lambda: Model())
    monkeypatch.setattr(assistant, "call", optimize)
    s = db.session()
    try:
        for answers, words, actions in (([step, KeyError("x")], "after the first changes", ["Optimized"]),
                                        ([step, IOError("x")], "lost the connection", ["Optimized"]),
                                        ([step, dict(empty)], "Done.", ["Optimized"]),
                                        ([dict(empty)], "could not finish", [])):
            told = assistant.ask(s, office, dict(asked))
            assert words in told["reply"] and told["actions"] == actions, told
        assert set(sent) == {4000}
        answers = [KeyError("x")]
        with pytest.raises(KeyError):
            assistant.ask(s, office, dict(asked))
    finally:
        s.close()


def test_a_page_instead_of_an_answer_is_a_failure(monkeypatch):
    import io
    import urllib.request

    from fieldline.ai import claude_client
    for page in (b"<html>Sign in</html>", b"[]", b"\xff", b""):
        monkeypatch.setattr(urllib.request, "urlopen", lambda req, timeout, page=page: io.BytesIO(page))
        with pytest.raises(IOError):
            claude_client.ClaudeClient("http://localhost", "k", "m").message({})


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
        for said in ("Dana and Priya are out", "Sam is out tomorrow, Sam Lee covers", "Sick: Dana. Priya covers",
                     "Dana, Priya are out", "Dana, Priya will be out"):
            with pytest.raises(Status):
                assistant.absent(None, w.fold(said))
        for said in ("Nobody is out", "Dana is not out tomorrow", "Dana isn't sick", "Is Dana off tomorrow?",
                     "Dana is back from time off", "Don't mark Dana off", "Dana cannot be out tomorrow",
                     "Dana hasn't been out", "Cancel Dana's day off", "Could Dana be out tomorrow",
                     "Has Dana called in sick", "Who covers for Dana when she is off", "Dana was out yesterday",
                     "Can Dana take the off-hours job", "Dana is out until friday",
                     "Dana is out on monday and tuesday", "Who is out, Dana"):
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


def test_a_status_from_nowhere_is_refused(client):
    path = "/api/jobs/" + _job_of(client, "t102", "REPAIR")["id"] + "/status"
    for lat, lng in ((1e300, 0), (5000, 0), (0, 181)):
        assert post(client, path, SECOND_TECHNICIAN, {"status": "ON_SITE", "lat": lat, "lng": lng}).status_code == 400
    assert ok(post(client, path, SECOND_TECHNICIAN, {"status": "ON_SITE", "lat": 90, "lng": -180}))


def test_a_signature_is_a_picture(client):
    path = _on_site(client)
    assert _sign(client, path, png="<script>" * 20).status_code == 400
    ok(_sign(client, path))


def _new_job(client, **more):
    start = clock.wall() + 3600000
    site = ok(get(client, "/api/dispatch/sites", DISPATCHER))[0]["id"]
    return post(client, "/api/dispatch/jobs", DISPATCHER, dict({
        "siteId": site, "title": "Pump", "kind": "REPAIR", "durationMinutes": 60, "windowStart": start,
        "windowEnd": start + 7200000, "priority": 3}, **more))


def test_what_a_column_cannot_hold_is_refused(client):
    made = ok(_new_job(client, excludedTechs=["t101"] * 100))
    s = db.session()
    try:
        assert s.get(Job, made["id"]).excluded_techs == "t101"
        for i in range(8):
            s.add(Technician(id="long-%d-" % i + "x" * 32, username="", name="N", initials="N", color=1, skills="HVAC",
                             home_lat=45.5, home_lng=-122.6, home_label="", lat=45.5, lng=-122.6, seen_at=0,
                             max_drive_minutes=60, regular_minutes_per_week=2400, max_minutes_per_week=2400, active=0,
                             certifications="", territories="", max_jobs_per_day=8, max_minutes_per_day=600,
                             rate_id=""))
        s.commit()
    finally:
        s.close()
    assert _new_job(client, excludedTechs=["long-%d-" % i + "x" * 32 for i in range(8)]).status_code == 400
    assert _new_job(client, windowStart=1e300, windowEnd=2e300).status_code == 400
    assert _new_job(client, title="Pu\0mp").status_code == 400


def test_a_photo_is_stored_whoever_has_the_job_since(client, monkeypatch):
    path = _on_site(client)
    real = jobs.wants_assist

    def replanned(s, username):
        s.get(Job, path[len("/api/jobs/"):]).tech_id = "t103"
        return real(s, username)

    monkeypatch.setattr(jobs, "wants_assist", replanned)
    ok(post(client, path + "/photos", SECOND_TECHNICIAN, {"data": PIXEL, "mime": "image/png", "note": ""}))


def test_what_was_signed_stays_with_who_did_it(client):
    path = _on_site(client)
    ok(_sign(client, path))
    s = db.session()
    try:
        s.get(Technician, "t102").active = 0
        s.commit()
        planner.optimize(s, "test")
        assert s.scalar(select(func.count()).select_from(Job).where(
            Job.tech_id == "t102", Job.status == "SCHEDULED", Job.planned_start > clock.wall())) == 0
    finally:
        s.close()
    assert ok(get(client, path, DISPATCHER))["techId"] == "t102"
    assert ok(get(client, path + "/signature", DISPATCHER))["verified"] is True


def _held(s):
    return sorted(s.scalars(select(Job.previous_tech_id).where(Job.status.in_(["AWAITING_PARTS", "BLOCKED"]))).all())


def test_a_first_start_that_was_stopped_goes_on(client):
    s = db.session()
    try:
        assert _held(s) == ["t110", "t112"]
        demo_accounts.seed(s)
        assert _held(s) == ["t110", "t112"]
        # Stopped between the two.
        for job in s.scalars(select(Job).where(Job.previous_tech_id == "t112")).all():
            job.previous_tech_id = ""
            job.status = "UNASSIGNED"
        s.commit()
        demo_accounts.seed(s)
        assert _held(s) == ["t110", "t112"]
        # And before there was a plan.
        for job in s.scalars(select(Job)).all():
            job.previous_tech_id = ""
            job.status = "UNASSIGNED"
            job.tech_id = ""
            job.planned_start = 0
        for run in s.scalars(select(ScheduleRun)).all():
            s.delete(run)
        s.commit()
        demo_accounts.seed(s)
        assert s.scalar(select(func.count()).select_from(ScheduleRun)) == 1
        assert _held(s) == ["t110", "t112"]
    finally:
        s.close()


def test_dates_are_read_as_java_reads_them():
    for bad in ("2027- 1-31", "2027-+1-31", "1_27-03-31", "\u0662\u0660\u0662\u0667-01-31", "2027-02-29"):
        with pytest.raises(ValueError):
            horizon.parse_date(bad)
    h = planner.horizon()
    assert planner.until("9999-12-31", h) == planner._MAX_INT
    assert not planner.lapsed_by("9999-12-31", clock.wall())
    assert len(h.label(300000000000000)) == 9
    assert len(h.time(-300000000000000)) == 5


def test_a_time_the_clocks_skip_is_when_they_do():
    from zoneinfo import ZoneInfo
    z = ZoneInfo("America/Los_Angeles")
    h = horizon.Horizon(z, datetime(2027, 3, 14).date(), 2)
    assert [h.at(0, m) for m in (60, 119, 120, 150, 179, 180, 240)] == [60, 119, 120, 120, 120, 120, 180]
    h = horizon.Horizon(z, datetime(2026, 11, 1).date(), 2)
    assert [h.at(0, m) for m in (60, 90, 120)] == [60, 90, 180]


def test_the_search_has_a_budget(monkeypatch):
    monkeypatch.setattr(planner.config, "get", lambda name, default=None: "0")
    assert planner.iterations() == 50


@pytest.mark.skipif(db.engine().url.get_backend_name() == "sqlite", reason="SQLite has one writer at a time and locks no row")
@pytest.mark.parametrize("closing", ["sign", "hold"])
def test_who_comes_second_waits(client, closing):
    path = _on_site(client) if closing == "sign" else ""
    job_id = path[len("/api/jobs/"):] if path else _job_of(client, "t102", "REPAIR")["id"]
    me = {"username": SECOND_TECHNICIAN, "techId": "t102", "dispatcher": False}
    first = db.session()
    out = []

    def second():
        s = db.session()
        try:
            if closing == "sign":
                jobs.save_checklist(s, me, job_id, {"notes": "too late"})
            else:
                jobs.hold(s, job_id, "BLOCKED", [])
            s.commit()
            out.append("stored")
        except Exception as error:
            s.rollback()
            out.append(getattr(error, "code", error))
        finally:
            s.close()

    try:
        if closing == "sign":
            jobs.sign(first, me, job_id, {"signerName": "Chris", "png": DRAWING})
        else:
            jobs.advance(first, me, job_id, "EN_ROUTE", 0, 0)
        t = threading.Thread(target=second)
        t.start()
        t.join(1)
        assert t.is_alive(), out
        first.commit()
        t.join(20)
    finally:
        first.close()
    assert out == [409]
