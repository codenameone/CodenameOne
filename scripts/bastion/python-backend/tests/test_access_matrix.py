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
"""``AccessMatrixTest``: who may reach what -- the admin routes for admins
only, the rest for anyone signed in, and nothing for a stranger."""
import api

ADMINS = ("/api/admin/audit/verify", "/api/admin/ledger/verify")
SIGNED_IN = ("/api/me",)


def test_strangers_are_asked_to_sign_in(client):
    for path in ADMINS + SIGNED_IN:
        assert api.get(client, path).status_code == 401, path


def test_customers_cannot_reach_the_admin_routes(client):
    token = api.token(client, api.CUSTOMER)
    for path in ADMINS:
        assert api.get(client, path, token).status_code == 403, path
    for path in SIGNED_IN:
        assert api.get(client, path, token).status_code == 200, path


def test_admins_find_the_records_intact(client):
    token = api.token(client, api.ADMIN)
    for path in ADMINS:
        answer = api.get(client, path, token)
        assert answer.status_code == 200, path
        assert api.parse(answer)["intact"] is True, (path, api.text(answer))


def test_a_forged_token_is_refused(client):
    token = api.token(client, api.CUSTOMER)
    assert api.get(client, "/api/me", token[:-4] + "AAAA").status_code == 401
