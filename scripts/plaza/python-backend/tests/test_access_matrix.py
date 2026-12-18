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
"""``AccessMatrixTest``: who may call each of the paths for preferences, the
profile, moderation and administration -- every one of them, with tokens earned
by signing in.

A list and not a sample, because the rule for a path is written once, far from
the method it guards, and a path left out of it is open to everybody.
"""
import api
from plaza.account import demo_accounts

# What any signed-in user may call. GET first: those are also asked for with a
# member's token, and reading changes nothing.
SIGNED_IN = [
    "GET /api/account/preferences",
    "GET /api/account/profile",
    "PUT /api/account/preferences",
    "PUT /api/account/profile",
    "POST /api/account/password",
    "POST /api/account/delete",
    "POST /api/account/push",
    "POST /api/account/push/remove",
    "GET /api/people/requests",
    "GET /api/people?q=a",
    "GET /api/notifications",
    "POST /api/people/no-one/follow",
    "POST /api/people/no-one/unfollow",
    "POST /api/people/no-one/accept",
    "POST /api/people/no-one/decline",
    "POST /api/groups",
    "POST /api/groups/no-group/join",
    "POST /api/groups/no-group/leave",
    "POST /api/notifications/read",
]

# What anybody may read, signed in or not: a profile, its lists and the groups,
# shown to whoever asks.
PUBLIC = [
    "GET /api/people/member@plaza.example",
    "GET /api/people/member@plaza.example/followers",
    "GET /api/people/member@plaza.example/following",
    "GET /api/groups",
]

# What a moderator or an admin may call. A path is judged by the door alone: a
# refusal is a 401 or a 403, and whatever else it answers got in.
STAFF = [
    "GET /api/moderation/reports",
    "GET /api/moderation/queue",
    "POST /api/moderation/reports/no-such-report/resolve",
    "POST /api/moderation/posts/no-such-post/hide",
    "POST /api/moderation/post/no-such-post",
]

ADMINS = [
    "GET /api/admin/stats",
    "GET /api/admin/stats/series?days=7",
    "GET /api/admin/users",
    "GET /api/admin/users/member@plaza.example",
    "POST /api/admin/users/member@plaza.example/flag",
    "POST /api/admin/users/member@plaza.example/roles",
    "POST /api/admin/users/member@plaza.example/suspend",
]


def answer(client, call, token):
    method, path = call.split(" ", 1)
    headers = {"Host": api.HOST}
    if token is not None:
        headers["Authorization"] = "Bearer " + token
    if method == "GET":
        return client.get(path, headers=headers).status_code
    return client.open(path, method=method, data="{}", content_type="application/json",
                       headers=headers).status_code


def refused(client, calls, token, status):
    for call in calls:
        assert answer(client, call, token) == status, call


def admitted(client, calls, token):
    """The readers among ``calls`` get past the door."""
    for call in calls:
        if call.startswith("GET "):
            status = answer(client, call, token)
            assert status != 401 and status != 403, call + " answered " + str(status)


def admitted_all(client, calls, token):
    for call in calls:
        status = answer(client, call, token)
        assert status != 401 and status != 403, call + " answered " + str(status)


def sign_in(client, who):
    return api.token(client, who, demo_accounts.PASSWORD)


def test_nothing_is_answered_without_signing_in(client):
    refused(client, SIGNED_IN, None, 401)
    refused(client, STAFF, None, 401)
    refused(client, ADMINS, None, 401)
    refused(client, SIGNED_IN, "not-a-token", 401)


def test_profiles_and_groups_are_read_without_signing_in(client):
    for call in PUBLIC:
        status = answer(client, call, None)
        assert status != 401 and status != 403, call + " answered " + str(status)


def test_a_member_is_kept_out_of_moderation_and_administration(client):
    member = sign_in(client, demo_accounts.MEMBER)
    refused(client, STAFF, member, 403)
    refused(client, ADMINS, member, 403)
    admitted(client, SIGNED_IN, member)


def test_a_moderator_reaches_moderation_and_is_kept_out_of_administration(client):
    moderator = sign_in(client, demo_accounts.MODERATOR)
    refused(client, ADMINS, moderator, 403)
    admitted_all(client, STAFF, moderator)
    admitted(client, SIGNED_IN, moderator)


def test_an_admin_reaches_moderation_and_administration(client):
    admin = sign_in(client, demo_accounts.ADMIN)
    admitted(client, ADMINS, admin)
    admitted_all(client, STAFF, admin)
    admitted(client, SIGNED_IN, admin)
