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

"""``AccountTest``: opening an account, signing in, proving a phone number."""
import api
from api import ALICE, DEMO_PASSWORD, get, ok, post


def registration(email, password):
    return {"email": email, "password": password, "displayName": "Test Person", "phone": "+1 (555) 010-9999"}


def bearer(client, username, password):
    return api.bearer(api.token(client, username, password))


def test_an_account_is_opened_then_signed_in_to(client):
    me = ok(post(client, "/api/account/register", body=registration("New.Person@Example.com", "a-long-password")))
    assert me["username"] == "new.person@example.com"
    assert me["phone"] == "+15550109999"
    assert me["admin"] is False
    assert me["phoneVerified"] is False
    again = ok(client.get("/api/me", headers=bearer(client, "NEW.PERSON@example.com", "a-long-password")))
    assert again["username"] == "new.person@example.com"
    assert again["displayName"] == "Test Person"


def test_an_account_that_cannot_be_opened_says_why(client):
    assert post(client, "/api/account/register", body=registration("short@example.com", "short")).status_code == 400
    assert post(client, "/api/account/register",
                body=registration("not-an-address", "a-long-password")).status_code == 400
    assert post(client, "/api/account/register",
                body=registration(ALICE, "a-long-password")).status_code == 409


def test_a_wrong_password_signs_nobody_in(client):
    assert api.session(client, ALICE, "not-the-password") is None
    assert api.session(client, ALICE, DEMO_PASSWORD) is not None


def test_the_api_wants_a_token(client):
    assert client.get("/api/me").status_code == 401
    assert client.get("/api/me", headers={"Authorization": "Bearer not-a-token"}).status_code == 401
    cookie = api.session(client, ALICE, DEMO_PASSWORD)
    assert client.get("/api/me", headers={"Cookie": "CN1SESSION=" + cookie}).status_code == 401


def _code(client, header):
    return ok(client.post("/api/account/phone/start", headers=header))["demoCode"]


def _verify(client, header, code):
    return post(client, "/api/account/phone/verify", body={"code": code}, token=header["Authorization"][7:])


def test_a_phone_number_is_proved_with_the_code_that_was_sent(client):
    ok(post(client, "/api/account/register", body=registration("phone@example.com", "a-long-password")))
    header = bearer(client, "phone@example.com", "a-long-password")
    code = _code(client, header)
    assert code is not None
    assert len(code) == 6
    assert client.post("/api/account/phone/start", headers=header).status_code == 429
    wrong = "000001" if code == "000000" else "000000"
    assert _verify(client, header, wrong).status_code == 400
    assert ok(_verify(client, header, code))["phoneVerified"] is True
    assert _verify(client, header, code).status_code == 400


def test_a_code_stays_good_when_another_is_sent_after_it(client):
    ok(post(client, "/api/account/register", body=registration("resend@example.com", "a-long-password")))
    header = bearer(client, "resend@example.com", "a-long-password")
    first = _code(client, header)
    api.sql("UPDATE phone_code SET sent_at = sent_at - 60000 WHERE username = :u", u="resend@example.com")
    second = _code(client, header)
    assert ok(_verify(client, header, first))["phoneVerified"] is True
    assert _verify(client, header, second).status_code == 400
    third = _code(client, header)
    api.sql("UPDATE phone_code SET sent_at = sent_at - 60000 WHERE username = :u", u="resend@example.com")
    fourth = _code(client, header)
    api.sql("UPDATE phone_code SET previous_expires_at = 1 WHERE username = :u", u="resend@example.com")
    if third != fourth:
        assert _verify(client, header, third).status_code == 400
    assert _verify(client, header, fourth).status_code == 200


def _other(a, b):
    i = 0
    while True:
        candidate = str(1000000 + i)[1:]
        if candidate != a and candidate != b:
            return candidate
        i += 1


def test_the_code_before_keeps_the_guesses_it_had_left(client):
    ok(post(client, "/api/account/register", body=registration("budget@example.com", "a-long-password")))
    header = bearer(client, "budget@example.com", "a-long-password")
    first = _code(client, header)
    for _ in range(4):
        assert _verify(client, header, _other(first, first)).status_code == 400
    api.sql("UPDATE phone_code SET sent_at = sent_at - 60000 WHERE username = :u", u="budget@example.com")
    second = _code(client, header)
    assert _verify(client, header, _other(first, second)).status_code == 400
    if first != second:
        assert _verify(client, header, first).status_code == 400
    assert _verify(client, header, second).status_code == 200
