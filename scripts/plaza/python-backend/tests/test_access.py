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
"""``AccessTest``: who may call what, with tokens earned by signing in: these go
through the decoder and the role lookup the app's own requests go through."""
import api
from plaza.account import demo_accounts
from plaza.live import live_tickets


def test_each_role_reaches_its_own_part_of_the_api(client):
    member = api.token(client, demo_accounts.MEMBER, demo_accounts.PASSWORD)
    moderator = api.token(client, demo_accounts.MODERATOR, demo_accounts.PASSWORD)
    admin = api.token(client, demo_accounts.ADMIN, demo_accounts.PASSWORD)
    me = api.ok(api.get(client, "/api/me", token=member))
    assert me["moderator"] is False and me["admin"] is False
    assert api.get(client, "/api/admin/stats", token=member).status_code == 403
    # A moderator is a member too, and is not an admin.
    me = api.ok(api.get(client, "/api/me", token=moderator))
    assert me["moderator"] is True and me["member"] is True
    assert api.get(client, "/api/admin/users", token=moderator).status_code == 403
    assert "openReports" in api.ok(api.get(client, "/api/admin/stats", token=admin))
    assert api.get(client, "/api/admin/users", token=admin).status_code == 200


def test_a_role_granted_or_an_account_suspended_takes_effect_on_the_token_in_hand(client):
    username = api.member("promoted")
    token = api.token(client, username, api.PASSWORD)
    admin = api.token(client, demo_accounts.ADMIN, demo_accounts.PASSWORD)
    assert api.ok(api.get(client, "/api/me", token=token))["moderator"] is False
    made = api.ok(api.post(client, "/api/admin/users/" + username + "/roles", token=admin,
                           body={"moderator": True, "admin": False}))
    assert made["moderator"] is True
    # The same token: the role is read from the account, not from it.
    assert api.ok(api.get(client, "/api/me", token=token))["moderator"] is True
    made = api.ok(api.post(client, "/api/admin/users/" + username + "/suspend", token=admin,
                           body={"suspended": True}))
    assert made["suspended"] is True
    assert api.get(client, "/api/me", token=token).status_code == 401
    assert api.session(client, username, api.PASSWORD) is None
    api.ok(api.post(client, "/api/admin/users/" + username + "/suspend", token=admin, body={"suspended": False}))
    assert api.get(client, "/api/me", token=token).status_code == 200


def test_an_admin_cannot_lock_themselves_out(client):
    admin = api.token(client, demo_accounts.ADMIN, demo_accounts.PASSWORD)
    me = demo_accounts.ADMIN
    assert api.post(client, "/api/admin/users/" + me + "/roles", token=admin,
                    body={"moderator": False, "admin": False}).status_code == 400
    assert api.post(client, "/api/admin/users/" + me + "/suspend", token=admin,
                    body={"suspended": True}).status_code == 400
    assert api.post(client, "/api/admin/users/nobody@test.example/suspend", token=admin,
                    body={"suspended": True}).status_code == 404


def test_a_live_ticket_is_good_once(client):
    member = api.token(client, demo_accounts.MEMBER, demo_accounts.PASSWORD)
    assert client.post("/api/live/ticket").status_code == 401
    body = api.ok(api.post(client, "/api/live/ticket", token=member))
    assert body["expiresInSeconds"] == 30
    ticket = body["ticket"]
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) == demo_accounts.MEMBER
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) is None
    assert api.within(lambda s: live_tickets.redeem(s, "not-a-ticket")) is None
