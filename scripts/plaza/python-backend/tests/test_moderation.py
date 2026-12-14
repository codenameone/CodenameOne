#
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
"""``ModerationTest``: what an admin does about an account: flag it, block it,
change its roles, and the record that is kept of each."""
import pytest

import api
from plaza.account import accounts, demo_accounts
from plaza.web import Status

ADMIN = demo_accounts.ADMIN


def test_an_account_is_flagged_then_blocked_and_the_record_says_why(client):
    who = api.member("troublesome")
    token = api.token(client, who, api.PASSWORD)
    before = api.ok(api.get(client, "/api/admin/stats", ADMIN))
    # A flag says why, and changes nothing the account can do.
    assert api.post(client, "/api/admin/users/" + who + "/flag", ADMIN, {"flagged": True}).status_code == 400
    flagged = api.ok(api.post(client, "/api/admin/users/" + who + "/flag", ADMIN,
                              {"flagged": True, "reason": "Rude to two members"}))
    assert flagged["flagged"] is True
    assert flagged["flagReason"] == "Rude to two members"
    assert flagged["suspended"] is False
    me = api.ok(api.get(client, "/api/me", token=token, extra={"Host": api.HOST}))
    assert me["flagged"] is True
    after = api.ok(api.get(client, "/api/admin/stats", ADMIN))
    assert after["flaggedUsers"] == before["flaggedUsers"] + 1
    # A block is what stops it: the token in hand, and signing in again.
    blocked = api.ok(api.post(client, "/api/admin/users/" + who + "/suspend", ADMIN,
                              {"suspended": True, "reason": "And then a third"}))
    assert blocked["suspended"] is True
    assert api.get(client, "/api/me", token=token, extra={"Host": api.HOST}).status_code == 401
    assert api.get(client, "/api/account/preferences", token=token, extra={"Host": api.HOST}).status_code == 401
    assert api.session(client, who, api.PASSWORD) is None
    # The account's record, newest first: who did what, and why.
    detail = api.ok(api.get(client, "/api/admin/users/" + who, ADMIN))
    assert detail["user"]["username"] == who
    events = detail["events"]
    assert len(events) == 2
    block = events[0]
    assert block["action"] == "block"
    assert block["reason"] == "And then a third"
    assert block["by"] == ADMIN
    assert block["at"] > 0
    assert events[1]["action"] == "flag"
    # Both are undone, and that is recorded too.
    api.ok(api.post(client, "/api/admin/users/" + who + "/suspend", ADMIN, {"suspended": False}))
    unflagged = api.ok(api.post(client, "/api/admin/users/" + who + "/flag", ADMIN, {"flagged": False}))
    assert unflagged["flagged"] is False
    assert unflagged["flagReason"] == ""
    assert api.get(client, "/api/me", token=token, extra={"Host": api.HOST}).status_code == 200
    events = api.ok(api.get(client, "/api/admin/users/" + who, ADMIN))["events"]
    assert len(events) == 4
    assert events[0]["action"] == "unflag"
    assert events[1]["action"] == "unblock"
    assert api.get(client, "/api/admin/users/nobody@test.example", ADMIN).status_code == 404


def test_an_admin_who_was_just_removed_changes_nobody(client):
    # Two admins taking each other's role at the same moment were both
    # authorized before either committed. The one whose turn comes second is
    # looked at again inside its transaction, and by then is no admin.
    first = api.member("admin-one")
    second = api.member("admin-two")
    api.within(lambda s: accounts.set_roles(s, ADMIN, first, False, True))
    api.within(lambda s: accounts.set_roles(s, ADMIN, second, False, True))
    api.within(lambda s: accounts.set_roles(s, first, second, False, False))
    with pytest.raises(Status) as refused:
        api.within(lambda s: accounts.set_roles(s, second, first, False, False))
    assert refused.value.code == 403
    with pytest.raises(Status) as refused:
        api.within(lambda s: accounts.suspend(s, second, first, True, ""))
    assert refused.value.code == 403
    described = api.within(lambda s: accounts.describe(s, first))
    assert described["admin"], "the first admin is one still"
    assert not described["suspended"], "and is not blocked"


def test_the_demo_data_has_a_flagged_member_with_a_history(client):
    detail = api.ok(api.get(client, "/api/admin/users/" + demo_accounts.FLAGGED_MEMBER, ADMIN))
    assert detail["user"]["flagged"] is True
    assert detail["events"][0]["by"] == demo_accounts.MODERATOR
    assert detail["events"][0]["action"] == "flag"


def test_a_moderators_role_is_granted_and_withdrawn_and_recorded(client):
    who = api.member("to-moderate")
    made = api.ok(api.post(client, "/api/admin/users/" + who + "/roles", ADMIN,
                           {"moderator": True, "admin": False}))
    assert made["moderator"] is True and made["member"] is True
    made = api.ok(api.post(client, "/api/admin/users/" + who + "/roles", ADMIN,
                           {"moderator": False, "admin": False}))
    assert made["moderator"] is False
    events = api.ok(api.get(client, "/api/admin/users/" + who, ADMIN))["events"]
    assert len(events) == 2
    assert events[0]["by"] == ADMIN
