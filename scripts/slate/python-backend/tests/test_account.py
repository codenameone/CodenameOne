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
from api import get, ok, post
from slate.account import demo_accounts

D = demo_accounts


def registration(email, password):
    return {"email": email, "password": password, "displayName": "Test Person", "phone": "+1 (555) 010-9999"}


def bearer(client, username, password):
    return api.bearer(api.token(client, username, password))


def execute(sql, **params):
    from sqlalchemy import text
    from slate import db
    s = db.session()
    try:
        s.execute(text(sql), params)
        s.commit()
    finally:
        s.close()


def test_an_account_is_opened_then_signed_in_to(client):
    me = ok(post(client, "/api/account/register", body=registration("New.Customer@Example.com", "a-long-password")))
    # The name is the address in lower case, and the phone number is stored
    # in one form however it was typed.
    assert me["username"] == "new.customer@example.com"
    assert me["phone"] == "+15550109999"
    assert me["client"] is True
    assert me["provider"] is False
    assert me["owner"] is False
    assert me["phoneVerified"] is False
    # Signing in is not case sensitive about the address either.
    again = ok(client.get("/api/me", headers=bearer(client, "NEW.CUSTOMER@example.com", "a-long-password")))
    assert again["username"] == "new.customer@example.com"
    assert again["displayName"] == "Test Person"


def test_an_account_that_cannot_be_opened_says_why(client):
    assert post(client, "/api/account/register", body=registration("short@example.com", "short")).status_code == 400
    assert post(client, "/api/account/register",
                body=registration("not-an-address", "a-long-password")).status_code == 400
    assert post(client, "/api/account/register",
                body=registration(D.CLIENT, "a-long-password")).status_code == 409


def test_a_wrong_password_signs_nobody_in(client):
    assert api.session(client, D.CLIENT, "not-the-password") is None
    assert api.session(client, D.CLIENT, D.PASSWORD) is not None


def test_the_api_wants_a_token(client):
    assert client.get("/api/me").status_code == 401
    assert client.get("/api/me", headers={"Authorization": "Bearer not-a-token"}).status_code == 401
    # A session is for signing in. It is not a way into the API.
    cookie = api.session(client, D.CLIENT, D.PASSWORD)
    assert client.get("/api/me", headers={"Cookie": "CN1SESSION=" + cookie}).status_code == 401


def _verify(client, header, code):
    return client.post("/api/account/phone/verify", json={"code": code}, headers=header)


def _code(client, header):
    return ok(client.post("/api/account/phone/start", headers=header))["demoCode"]


def _other(a, b):
    i = 0
    while True:
        candidate = str(1000000 + i)[1:]
        if candidate != a and candidate != b:
            return candidate
        i += 1


def _wait(username):
    # The wait between codes has passed.
    execute("UPDATE phone_code SET sent_at = sent_at - 60000 WHERE username = :u", u=username)


def test_a_phone_number_is_proved_with_the_code_that_was_sent(client):
    me = ok(post(client, "/api/account/register", body=registration("phone@example.com", "a-long-password")))
    assert me["phoneVerified"] is False
    header = bearer(client, "phone@example.com", "a-long-password")
    challenge = ok(client.post("/api/account/phone/start", headers=header))
    # A test server sends no text message, so it says what the code was.
    code = challenge["demoCode"]
    assert code is not None
    assert len(code) == 6
    # A second code straight away is refused: each is a text message.
    assert client.post("/api/account/phone/start", headers=header).status_code == 429
    wrong = "000001" if code == "000000" else "000000"
    assert _verify(client, header, wrong).status_code == 400
    assert ok(_verify(client, header, code))["phoneVerified"] is True
    # Used up: the same code is not good twice.
    assert _verify(client, header, code).status_code == 400


def test_a_code_stays_good_when_another_is_sent_after_it(client):
    post(client, "/api/account/register", body=registration("resend@example.com", "a-long-password"))
    header = bearer(client, "resend@example.com", "a-long-password")
    first = _code(client, header)
    _wait("resend@example.com")
    second = _code(client, header)
    assert ok(_verify(client, header, first))["phoneVerified"] is True
    assert _verify(client, header, second).status_code == 400
    # Once the first has expired it is no longer good, though the second is.
    third = _code(client, header)
    _wait("resend@example.com")
    fourth = _code(client, header)
    execute("UPDATE phone_code SET previous_expires_at = 1 WHERE username = :u", u="resend@example.com")
    if third != fourth:
        assert _verify(client, header, third).status_code == 400
    assert _verify(client, header, fourth).status_code == 200


def test_the_code_before_keeps_the_guesses_it_had_left(client):
    post(client, "/api/account/register", body=registration("budget@example.com", "a-long-password"))
    header = bearer(client, "budget@example.com", "a-long-password")
    first = _code(client, header)
    # Four of the five guesses (PhoneVerification.MAX_ATTEMPTS) spent.
    for _ in range(4):
        assert _verify(client, header, _other(first, first)).status_code == 400
    _wait("budget@example.com")
    second = _code(client, header)
    # The first code's last guess, spent on a wrong one.
    assert _verify(client, header, _other(first, second)).status_code == 400
    # Now the first is out of guesses, though the second is not.
    if first != second:
        assert _verify(client, header, first).status_code == 400
    assert _verify(client, header, second).status_code == 200
