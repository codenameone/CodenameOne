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
"""``AdminTest``: the admin console, suspensions, crew limits, the policy
and the staffing report."""
import threading

import pytest
from sqlalchemy import select

from api import ADMIN, DEMO_PASSWORD, DISPATCHER, PASSWORD, get, ok, post, put, technician, token

from fieldline import db
from fieldline.account import accounts, preferences
from fieldline.domain import Preference, Profile, ScheduleChange, ScheduleRun, SignIn, Technician
from fieldline.field import crew, notices, planner
from fieldline.push import push_devices
from fieldline.web import Status


def _dispatcher(client):
    return token(client, DISPATCHER, DEMO_PASSWORD)


def _admin(client):
    return token(client, ADMIN, DEMO_PASSWORD)


def _tech(username):
    s = db.session()
    try:
        t = crew.of(s, username)
        return t.id, bool(t.active), t.max_drive_minutes
    finally:
        s.close()


def test_only_an_admin_reaches_the_console(client):
    assert get(client, "/api/admin/accounts", token=_dispatcher(client)).status_code == 403
    admin = _admin(client)
    assert "username" in ok(get(client, "/api/admin/accounts", token=admin))[0]
    assert len(ok(get(client, "/api/admin/technicians", token=admin))) == 12


def test_a_suspended_account_is_turned_away_and_taken_off_the_plan(client):
    username = technician("suspended")
    mine = token(client, username, PASSWORD)
    admin = _admin(client)
    assert get(client, "/api/my/availability", token=mine).status_code == 200
    changed = ok(post(client, "/api/admin/accounts", token=admin, body={
        "username": username, "technician": True, "dispatcher": False, "admin": False, "suspended": True}))
    assert changed["suspended"] is True
    # The whole crew reads the plan's history, and the address is not theirs to know.
    runs = [run["summary"] for run in ok(get(client, "/api/dispatch/runs", token=_dispatcher(client)))]
    assert any(run.startswith("Crew changed: suspended") for run in runs)
    assert not any("@" in run for run in runs)
    # The token it already holds stops working on its next request.
    assert get(client, "/api/my/availability", token=mine).status_code == 401
    assert _tech(username)[1] is False
    changed = ok(post(client, "/api/admin/accounts", token=admin, body={
        "username": username, "technician": True, "dispatcher": True, "admin": False, "suspended": False}))
    assert changed["dispatcher"] is True
    assert _tech(username)[1] is True
    s = db.session()
    try:
        now = accounts.describe(s, username)
    finally:
        s.close()
    assert now["dispatcher"] is True
    assert now["suspended"] is False


def test_the_office_sets_the_regular_hours(client):
    username = technician("hours")
    mine = token(client, username, PASSWORD)
    stored = ok(get(client, "/api/my/availability", token=mine))

    def save(week, **limits):
        return put(client, "/api/my/availability", token=mine, body=dict(stored, week=week, **limits))

    day = [{"day": 1, "start": i * 60, "end": i * 60 + 60} for i in range(4)]
    saved = ok(save(day[:3], regularHoursPerWeek=1, maxHoursPerWeek=30))
    assert saved["regularHoursPerWeek"] == stored["regularHoursPerWeek"]
    assert saved["maxHoursPerWeek"] == 30
    assert len(saved["week"]) == 3
    assert save(day).status_code == 400
    s = db.session()
    try:
        tech = crew.by_username(s, username)
        wanted = {"id": tech.id, "skills": ["HVAC"], "maxDriveMinutes": 60, "regularMinutesPerWeek": 2400,
                  "maxMinutesPerWeek": 2400, "active": True}
        dated = "GAS_SAFE=2027-03-31"
        assert crew.change(s, dict(wanted, certifications=[dated] * 40))["certifications"] == [dated]
        with pytest.raises(Status):
            crew.change(s, dict(wanted, certifications=[dated, "GAS_SAFE"]))
    finally:
        s.rollback()
        s.close()


def test_two_requests_that_replan_do_not_wait_for_each_other(app, monkeypatch):
    # One had the planner's lock and needed the connection, the other had the
    # connection from its sign-in and needed the lock: both waited until the
    # pool gave up.
    username = technician("replanned")
    asked = threading.Event()
    answers = []

    def optimize():
        answers.append(post(app.test_client(), "/api/dispatch/optimize", DISPATCHER).status_code)

    other = threading.Thread(target=optimize)
    begin = db.begin_exclusive
    publish = planner.publish
    solve = planner.solve

    def beginning():
        # On SQLite it waits here, for the turn the first request has.
        if threading.current_thread() is other and db._sqlite.locked():
            asked.set()
        return begin()

    def publishing(s, body):
        if threading.current_thread() is other:
            asked.set()
        return publish(s, body)

    def solving(*args):
        if threading.current_thread() is not other and other.ident is None:
            other.start()
            asked.wait(30)
        return solve(*args)

    monkeypatch.setattr(db, "begin_exclusive", beginning)
    monkeypatch.setattr(planner, "publish", publishing)
    monkeypatch.setattr(planner, "solve", solving)
    changed = post(app.test_client(), "/api/admin/accounts", ADMIN, {
        "username": username, "technician": True, "dispatcher": False, "admin": False, "suspended": True})
    other.join(60)
    assert asked.is_set(), "the requests did not overlap"
    assert changed.status_code == 200
    assert answers == [200]


def test_who_waits_for_the_planner_holds_no_row(app):
    # The plan may need the row, and would wait for it while it has the lock.
    if db.engine().url.get_backend_name() == "sqlite":
        pytest.skip("SQLite has one writer")
    username = technician("waiting")
    mine = token(app.test_client(), username, PASSWORD)
    stored = ok(get(app.test_client(), "/api/my/availability", token=mine))
    answers = []

    def save():
        answers.append(put(app.test_client(), "/api/my/availability", token=mine, body=stored).status_code)

    other = threading.Thread(target=save)
    s = db.session()
    try:
        with planner._lock:
            other.start()
            other.join(2)
            assert other.is_alive(), "it waits for the lock"
            tech = select(Technician).where(Technician.username == username)
            assert s.scalars(tech.with_for_update(nowait=True)).one().username == username
            s.rollback()
    finally:
        s.close()
        other.join(60)
    assert answers == [200]


def test_who_is_no_admin_any_more_changes_nobody(client):
    # As when two admins withdraw each other's role at the same moment, and this
    # is the second.
    was, other = technician("demoted"), technician("still")
    s = db.session()
    try:
        with pytest.raises(Status) as refused:
            accounts.change(s, was, {"username": other, "dispatcher": True, "technician": True})
        assert refused.value.code == 403
    finally:
        s.rollback()
        s.close()


def test_what_is_no_text_or_no_yes_is_not_taken_for_it(client):
    username = technician("typed")
    admin = _admin(client)
    assert post(client, "/api/admin/accounts", token=admin, body={"username": 5}).status_code == 400
    changed = ok(post(client, "/api/admin/accounts", token=admin, body={
        "username": username, "technician": True, "dispatcher": "false", "admin": "false", "suspended": "false"}))
    assert not changed["admin"] and not changed["dispatcher"] and not changed["suspended"]
    for wrong in ({"email": 5}, {"password": 12345678}, {"displayName": ["x"]}, {"phone": 5550112}):
        body = {"email": "typed.too@fieldline.example", "password": PASSWORD, "displayName": "T", "phone": "+15550112"}
        body.update(wrong)
        assert post(client, "/api/account/register", body=body).status_code == 400, wrong
    mine = token(client, username, PASSWORD)
    assert post(client, "/api/account/delete", token=mine, body={"password": 5}).status_code == 400
    assert put(client, "/api/account/preferences", token=mine, body={"theme": 5}).status_code == 400
    # A body may be nested deeper than the stack goes, and is read all the way.
    for opened, closed in (("[", "]"), ('{"a":', "}")):
        for inside, code in (("0", 200), ("NaN", 400)):
            deep = '{"theme":"dark","unused":' + opened * 700 + inside + closed * 700 + "}"
            answer = client.put("/api/account/preferences", data=deep, content_type="application/json",
                                headers={"Authorization": "Bearer " + mine})
            assert answer.status_code == code


def test_who_holds_an_account_makes_the_next_wait(client):
    first = db.session()
    if first.get_bind().url.get_backend_name() == "sqlite":
        first.close()
        pytest.skip("SQLite has one writer")
    username = technician("contended")
    second = db.session()
    saved = []

    def save():
        try:
            preferences.save(second, username, {"theme": "dark"})
            second.commit()
            saved.append(200)
        except Status as refused:
            second.rollback()
            saved.append(refused.code)

    try:
        # Read before the wait, as by the sign-in check.
        assert second.get(Profile, username) is not None
        accounts.hold(first, username)
        thread = threading.Thread(target=save)
        thread.start()
        thread.join(1)
        assert thread.is_alive(), "it waits"
        accounts.close(first, username, PASSWORD)
        thread.join(30)
        assert saved == [404]
        assert first.get(Preference, username) is None
    finally:
        first.close()
        second.close()


def test_an_admin_cannot_lock_themselves_out(client):
    admin = _admin(client)
    assert post(client, "/api/admin/accounts", token=admin, body={
        "username": ADMIN, "technician": False, "dispatcher": True, "admin": False,
        "suspended": False}).status_code == 400
    assert post(client, "/api/admin/accounts", token=admin, body={
        "username": ADMIN, "technician": False, "dispatcher": True, "admin": True,
        "suspended": True}).status_code == 400


def test_crew_limits_are_saved_and_checked(client):
    username = technician("skilled")
    tech_id = _tech(username)[0]
    admin = _admin(client)

    def change(**fields):
        b = {"id": tech_id, "skills": ["HVAC", "GAS"], "maxDriveMinutes": 90, "regularMinutesPerWeek": 2400,
             "maxMinutesPerWeek": 2700, "active": True}
        b.update(fields)
        return post(client, "/api/admin/technicians", token=admin, body=b)

    assert ok(change())["maxDriveMinutes"] == 90
    assert _tech(username)[2] == 90
    # A week longer than seventy hours is a typo, not a plan.
    assert change(skills=["HVAC"], maxMinutesPerWeek=6000).status_code == 400
    assert change(skills=[]).status_code == 400
    # Certificates carry an expiry, territories and the daily caps are kept.
    saved = ok(change(skills=["GAS"], certifications=["GAS_SAFE=2030-01-31"], territories=["NORTH"],
                      maxJobsPerDay=5, maxMinutesPerDay=480))
    assert saved["maxJobsPerDay"] == 5
    assert saved["certifications"][0] == "GAS_SAFE=2030-01-31"
    assert change(skills=["GAS"], certifications=["GAS_SAFE=next spring"]).status_code == 400


def test_the_policy_is_admin_only_and_validated(client):
    assert ok(get(client, "/api/admin/policy", token=_admin(client)))["breakMinutes"] == 30
    assert get(client, "/api/admin/policy", token=_dispatcher(client)).status_code == 403


def test_the_staffing_report_covers_every_day(client):
    # Two weeks is as far as the planner looks.
    for asked, covered in ((7, 7), (14, 14), (28, 14), (0, 1)):
        report = ok(get(client, "/api/dispatch/staffing?days=%d" % asked, token=_dispatcher(client)))
        assert len(report["days"]) == covered
        assert sum(d["workMinutes"] for d in report["days"]) == sum(t["workMinutes"] for t in report["technicians"])


def test_a_closed_account_leaves_no_address_in_the_plans(client):
    username = technician("leaver")
    s = db.session()
    try:
        planner.repair(s, planner.CREW, "Crew changed", username)
        s.commit()
        assert s.scalars(select(ScheduleRun).where(ScheduleRun.actor == username)).first() is not None
        # An earlier version put the address there.
        planner.repair(s, planner.CREW, "Crew changed: " + username, "test")
        s.add(SignIn(id="kept-by-a-lost-logout", username=username, expires_at=0))
        s.commit()
        accounts.close(s, username, PASSWORD)
        assert s.scalars(select(ScheduleRun).where(ScheduleRun.actor == username)).first() is None
        assert not any(username in run.summary for run in s.scalars(select(ScheduleRun)))
        assert s.scalars(select(SignIn).where(SignIn.username == username)).first() is None
        # It was still being worked out when the account was closed.
        planner.repair(s, planner.CREW, "Crew changed", username)
        s.commit()
        assert s.scalars(select(ScheduleRun).where(ScheduleRun.actor == username)).first() is None
    finally:
        s.close()


def test_whose_jobs_moved_is_told(client, monkeypatch):
    username = technician("notified")
    sent = []

    class Sender:
        def send(self, devices, message, listener):
            sent.append((devices.size(), str(message.toJson())))

    monkeypatch.setattr(notices, "sender", Sender)
    s = db.session()
    try:
        mine = crew.by_username(s, username).id
        push_devices.register(s, username, {"provider": "fcm", "token": "token-of-notified", "platform": "android"})
        for i, (frm, to) in enumerate(((mine, mine), ("t103", mine), ("t103", ""))):
            s.add(ScheduleChange(id="run-notices:%d" % i, run_id="run-notices", job_id="j", from_tech=frm, to_tech=to))
        s.flush()
        notices.schedule_changed(s, {"id": "run-notices", "changes": [{}]})
        assert len(sent) == 1
        assert sent[0][0] == 1
        assert "2 of your jobs" in sent[0][1]
    finally:
        s.rollback()
        s.close()
