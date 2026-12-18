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
"""``AccessTest``: who reaches which part of the API."""
from api import ADMIN, CREATOR, DEMO_PASSWORD, LEARNER, PASSWORD, get, learner, ok, post, token

from lingo.live import live_tickets


def test_each_role_reaches_its_own_part_of_the_api(client):
    as_learner = token(client, LEARNER, DEMO_PASSWORD)
    as_creator = token(client, CREATOR, DEMO_PASSWORD)
    me = ok(get(client, "/api/me", token=as_learner))
    assert me["learner"] is True and me["creator"] is False
    assert ok(get(client, "/api/me/stats", token=as_learner))["dailyGoal"] == 50
    assert get(client, "/api/studio", token=as_learner).status_code == 403
    studio = ok(get(client, "/api/studio", token=as_creator))
    assert len(studio["courses"]) == 2
    assert len(studio["sessions"]) == 3


def test_a_new_account_is_a_learner(client):
    username = learner("newcomer")
    mine = token(client, username, PASSWORD)
    assert ok(get(client, "/api/courses", token=mine))[0]["id"] == "spanish-travel"
    assert get(client, "/api/studio", token=mine).status_code == 403


def test_certificates_are_checked_without_signing_in(client):
    assert ok(get(client, "/api/verify/nonexistent"))["found"] is False
    assert get(client, "/api/courses").status_code == 401


def test_a_live_ticket_is_good_once(client):
    as_learner = token(client, LEARNER, DEMO_PASSWORD)
    assert post(client, "/api/live/ticket").status_code == 401
    issued = ok(post(client, "/api/live/ticket", token=as_learner))
    assert issued["expiresInSeconds"] == 30
    assert live_tickets.redeem(issued["ticket"]) == LEARNER
    assert live_tickets.redeem(issued["ticket"]) is None
    assert live_tickets.redeem("not-a-ticket") is None


def test_only_an_admin_makes_a_creator(client):
    username = learner("teacher")
    as_learner = token(client, LEARNER, DEMO_PASSWORD)
    as_creator = token(client, CREATOR, DEMO_PASSWORD)
    as_admin = token(client, ADMIN, DEMO_PASSWORD)
    change = {"username": username, "learner": True, "creator": True, "admin": False, "suspended": False}
    assert get(client, "/api/admin/accounts", token=as_learner).status_code == 403
    assert post(client, "/api/admin/accounts", body=change, token=as_creator).status_code == 403
    assert get(client, "/api/admin/accounts", token=as_admin).status_code == 200
    changed = ok(post(client, "/api/admin/accounts", body=change, token=as_admin))
    assert changed["creator"] is True and changed["learner"] is True
    teacher = token(client, username, PASSWORD)
    assert get(client, "/api/studio", token=teacher).status_code == 200
    # An admin cannot take away their own admin role.
    assert post(client, "/api/admin/accounts", token=as_admin,
                body={"username": ADMIN, "learner": False, "creator": True, "admin": False,
                      "suspended": False}).status_code == 400
