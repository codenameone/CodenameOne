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
"""``AccountTest``: opening an account and signing in to it."""
from api import DEMO_PASSWORD, TECHNICIAN, get, ok, post, session, token


def _registration(email, password):
    return {"email": email, "password": password, "displayName": "Test Person", "phone": "+1 (555) 010-9999"}


def test_an_account_is_opened_then_signed_in_to(client):
    opened = ok(post(client, "/api/account/register", body=_registration("New.Tech@Example.com", "a-long-password")))
    # The name is the address in lower case, and the phone number is stored
    # in one form however it was typed.
    assert opened["username"] == "new.tech@example.com"
    assert opened["phone"] == "+15550109999"
    # A new account is a technician on the crew, and no more.
    assert opened["technician"] is True and opened["dispatcher"] is False and opened["admin"] is False
    # Signing in is not case sensitive about the address either.
    me = ok(get(client, "/api/me", token=token(client, "NEW.TECH@example.com", "a-long-password")))
    assert me["username"] == "new.tech@example.com"
    assert me["displayName"] == "Test Person"


def test_an_account_that_cannot_be_opened_says_why(client):
    assert post(client, "/api/account/register", body=_registration("short@example.com", "short")).status_code == 400
    assert post(client, "/api/account/register",
                body=_registration("not-an-address", "a-long-password")).status_code == 400
    assert post(client, "/api/account/register", body=_registration(TECHNICIAN, "a-long-password")).status_code == 409


def test_a_wrong_password_signs_nobody_in(client):
    assert session(client, TECHNICIAN, "not-the-password") is None
    assert session(client, TECHNICIAN, DEMO_PASSWORD) is not None


def test_the_api_wants_a_token(client):
    assert get(client, "/api/me").status_code == 401
    assert client.get("/api/me", headers={"Authorization": "Bearer not-a-token"}).status_code == 401
    # A session is for signing in. It is not a way into the API.
    cookie = session(client, TECHNICIAN, DEMO_PASSWORD)
    assert client.get("/api/me", headers={"Cookie": "CN1SESSION=" + cookie}).status_code == 401
