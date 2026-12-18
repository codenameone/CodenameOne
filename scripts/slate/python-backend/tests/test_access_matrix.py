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

"""``AccessMatrixTest``: every route, against every kind of caller."""
import api
from slate.account import demo_accounts

D = demo_accounts

SIGNED_IN = [
    "GET /api/account/preferences",
    "GET /api/account/profile",
    "GET /api/payments/config",
    "GET /api/payments/methods",
    "GET /api/business",
    "GET /api/business/policy",
    "GET /api/locations",
    "GET /api/services",
    "GET /api/providers",
    "GET /api/slots?service=svc-1&location=loc-main&day=2030-01-07",
    "GET /api/appointments",
    "GET /api/appointments/history",
    "GET /api/waitlist",
    "PUT /api/account/preferences",
    "PUT /api/account/profile",
    "POST /api/account/password",
    "POST /api/account/delete",
    "POST /api/account/push",
    "POST /api/slots/find",
    "POST /api/appointments/hold",
    "POST /api/appointments/none/confirm",
    "POST /api/appointments/none/cancel",
    "POST /api/appointments/none/reschedule",
    "POST /api/waitlist",
    "POST /api/waitlist/none/cancel",
    "POST /api/payments/methods/setup",
]

PROVIDERS = [
    "GET /api/provider/me",
    "GET /api/provider/schedule?from=0&days=7",
    "GET /api/provider/hours",
    "GET /api/provider/time-off",
    "GET /api/provider/calendars",
    "GET /api/provider/calendars/config",
    "PUT /api/provider/me",
    "PUT /api/provider/hours",
    "POST /api/provider/time-off",
    "POST /api/provider/calendars",
    "POST /api/provider/calendars/none/sync",
    "POST /api/provider/busy",
    "POST /api/provider/appointments/none/complete",
    "POST /api/provider/appointments/none/no-show",
    "POST /api/provider/appointments/none/cancel",
]

OWNERS = [
    "GET /api/owner/services",
    "GET /api/owner/providers",
    "GET /api/owner/providers/provider@slate.example/hours",
    "GET /api/owner/locations",
    "GET /api/owner/resources",
    "GET /api/owner/schedule?day=2030-01-07",
    "GET /api/owner/dashboard",
    "GET /api/admin/users",
    "GET /api/admin/users/client@slate.example",
    "PUT /api/owner/business",
    "PUT /api/owner/policy",
    "PUT /api/owner/services",
    "PUT /api/owner/providers",
    "PUT /api/owner/providers/provider@slate.example/hours",
    "PUT /api/owner/locations",
    "PUT /api/owner/resources",
    "POST /api/owner/preview",
    "POST /api/admin/users/client@slate.example/flag",
    "POST /api/admin/users/client@slate.example/roles",
    "POST /api/admin/users/client@slate.example/suspend",
]


def _answer(client, call, token):
    method, path = call.split(" ", 1)
    headers = {"Authorization": "Bearer " + token} if token is not None else {}
    if method == "GET":
        return client.get(path, headers=headers).status_code
    return client.open(path, method=method, data="{}", content_type="application/json",
                       headers=headers).status_code


def _refused(client, calls, token, status):
    for call in calls:
        assert _answer(client, call, token) == status, call


def _admitted(client, calls, token):
    for call in calls:
        if call.startswith("GET "):
            status = _answer(client, call, token)
            assert status != 401 and status != 403, "%s answered %d" % (call, status)


def test_nothing_is_answered_without_signing_in(client):
    _refused(client, SIGNED_IN, None, 401)
    _refused(client, PROVIDERS, None, 401)
    _refused(client, OWNERS, None, 401)
    _refused(client, SIGNED_IN, "not-a-token", 401)


def test_a_client_is_kept_out_of_the_business_side(client):
    c = api.token(client, D.CLIENT, D.PASSWORD)
    _refused(client, PROVIDERS, c, 403)
    _refused(client, OWNERS, c, 403)
    _admitted(client, SIGNED_IN, c)


def test_a_provider_keeps_their_diary_and_does_not_run_the_business(client):
    p = api.token(client, D.PROVIDER, D.PASSWORD)
    _admitted(client, PROVIDERS, p)
    _admitted(client, SIGNED_IN, p)
    _refused(client, OWNERS, p, 403)


def test_the_owner_runs_the_business_and_keeps_no_diary(client):
    o = api.token(client, D.OWNER, D.PASSWORD)
    _admitted(client, OWNERS, o)
    _admitted(client, SIGNED_IN, o)
    # An owner who also takes bookings is given the provider role too;
    # owning the business is not having a diary in it.
    _refused(client, PROVIDERS, o, 403)
