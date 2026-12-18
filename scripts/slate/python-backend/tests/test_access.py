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

"""``AccessTest``: each role reaches its own part of the API, and the role
and the suspension are read from the account, not from the token."""
import api
from api import get, ok, post, token
from slate.account import accounts, demo_accounts
from slate.live import live_tickets

D = demo_accounts


def _as(client, method, path, tok, body=None):
    return api.send(client, method, path, token=tok, body=body)


def test_each_role_reaches_its_own_part_of_the_api(client):
    c = token(client, D.CLIENT, D.PASSWORD)
    p = token(client, D.PROVIDER, D.PASSWORD)
    o = token(client, D.OWNER, D.PASSWORD)
    assert ok(get(client, "/api/me", token=c))["provider"] is False
    assert get(client, "/api/provider/me", token=c).status_code == 403
    assert get(client, "/api/owner/dashboard", token=c).status_code == 403
    assert get(client, "/api/provider/me", token=p).status_code == 200
    assert get(client, "/api/admin/users", token=p).status_code == 403
    # A provider can book like anyone else.
    assert get(client, "/api/appointments", token=p).status_code == 200
    assert get(client, "/api/owner/dashboard", token=o).status_code == 200
    assert get(client, "/api/admin/users", token=o).status_code == 200


def test_every_listed_account_opens(client):
    o = token(client, D.OWNER, D.PASSWORD)
    users = api.within(lambda s: accounts.all_(s))
    assert users
    for u in users:
        username = u["username"]
        assert ok(get(client, "/api/admin/users/" + username, token=o))["user"]["username"] == username


def test_a_role_granted_or_an_account_suspended_takes_effect_on_the_token_in_hand(client):
    username = api.account("promoted")
    tok = token(client, username, api.PASSWORD)
    o = token(client, D.OWNER, D.PASSWORD)
    assert get(client, "/api/provider/me", token=tok).status_code == 403
    r = _as(client, "POST", "/api/admin/users/" + username + "/roles", o, {"provider": True, "owner": False})
    assert ok(r)["provider"] is True
    # The same token: the role is read from the account, not from it.
    assert get(client, "/api/provider/me", token=tok).status_code == 200
    r = _as(client, "POST", "/api/admin/users/" + username + "/suspend", o, {"suspended": True})
    assert ok(r)["suspended"] is True
    assert get(client, "/api/me", token=tok).status_code == 401
    assert api.session(client, username, api.PASSWORD) is None
    assert _as(client, "POST", "/api/admin/users/" + username + "/suspend", o, {"suspended": False}).status_code == 200
    assert get(client, "/api/me", token=tok).status_code == 200


def test_an_owner_cannot_lock_themselves_out(client):
    o = token(client, D.OWNER, D.PASSWORD)
    r = _as(client, "POST", "/api/admin/users/" + D.OWNER + "/roles", o, {"provider": False, "owner": False})
    assert r.status_code == 400
    r = _as(client, "POST", "/api/admin/users/" + D.OWNER + "/suspend", o, {"suspended": True})
    assert r.status_code == 400
    r = _as(client, "POST", "/api/admin/users/nobody@test.example/suspend", o, {"suspended": True})
    assert r.status_code == 404


def test_a_live_ticket_is_good_once(client):
    c = token(client, D.CLIENT, D.PASSWORD)
    assert api.post(client, "/api/live/ticket").status_code == 401
    body = ok(post(client, "/api/live/ticket", token=c))
    assert body["expiresInSeconds"] == 30
    ticket = body["ticket"]
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) == D.CLIENT
    assert api.within(lambda s: live_tickets.redeem(s, ticket)) is None
    assert api.within(lambda s: live_tickets.redeem(s, "not-a-ticket")) is None
