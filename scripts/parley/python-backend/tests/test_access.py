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

"""``AccessTest``: who may call what, and what a token in hand stays good for."""
import api
from api import ALICE, ADMIN, DEMO_PASSWORD, PASSWORD, bearer, ok, post
from parley.live import live_tickets


def test_each_role_reaches_its_own_part_of_the_api(client):
    user = api.token(client, ALICE, DEMO_PASSWORD)
    admin = api.token(client, ADMIN, DEMO_PASSWORD)
    assert ok(api.get(client, "/api/me", token=user))["admin"] is False
    assert api.get(client, "/api/conversations", token=user).status_code == 200
    assert api.get(client, "/api/admin/stats", token=user).status_code == 403
    assert api.get(client, "/api/admin/reports", token=user).status_code == 403
    assert ok(api.get(client, "/api/me", token=admin))["admin"] is True
    assert api.get(client, "/api/admin/stats", token=admin).status_code == 200
    assert api.get(client, "/api/admin/users", token=admin).status_code == 200
    assert api.get(client, "/api/conversations", token=admin).status_code == 200
    assert client.get("/api/conversations").status_code == 401
    assert client.get("/api/keys/" + ALICE).status_code == 401
    assert client.get("/api/media/anything").status_code == 401


def test_a_role_granted_or_an_account_suspended_takes_effect_on_the_token_in_hand(client):
    username = api.user("promoted")
    token = api.token(client, username, PASSWORD)
    admin = api.token(client, ADMIN, DEMO_PASSWORD)
    assert api.get(client, "/api/admin/stats", token=token).status_code == 403
    granted = ok(post(client, "/api/admin/users/" + username + "/roles", body={"admin": True}, token=admin))
    assert granted["admin"] is True
    assert api.get(client, "/api/admin/stats", token=token).status_code == 200
    suspended = ok(post(client, "/api/admin/users/" + username + "/suspend", body={"suspended": True},
                        token=admin))
    assert suspended["suspended"] is True
    assert api.get(client, "/api/me", token=token).status_code == 401
    assert api.session(client, username, PASSWORD) is None
    assert post(client, "/api/admin/users/" + username + "/suspend", body={"suspended": False},
                token=admin).status_code == 200
    assert api.get(client, "/api/me", token=token).status_code == 200


def test_an_admin_cannot_lock_themselves_out(client):
    admin = api.token(client, ADMIN, DEMO_PASSWORD)
    assert post(client, "/api/admin/users/" + ADMIN + "/roles", body={"admin": False}, token=admin).status_code == 400
    assert post(client, "/api/admin/users/" + ADMIN + "/suspend", body={"suspended": True},
                token=admin).status_code == 400
    assert post(client, "/api/admin/users/nobody@test.example/suspend", body={"suspended": True},
                token=admin).status_code == 404


def test_a_live_ticket_is_good_once(client):
    customer = api.token(client, ALICE, DEMO_PASSWORD)
    assert client.post("/api/live/ticket").status_code == 401
    made = ok(post(client, "/api/live/ticket", token=customer))
    assert made["expiresInSeconds"] == 30
    ticket = made["ticket"]
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) == ALICE
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) is None
    assert api.within(lambda s: live_tickets.redeem(s, "not-a-ticket")) is None
