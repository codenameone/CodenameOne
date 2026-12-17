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
"""``AccountTest``: opening an account, signing in to it and proving its phone
number, through the same requests the app makes."""
import api
from plaza.account import demo_accounts
from sqlalchemy import text as sql


def registration(email, password):
    return {"email": email, "password": password, "displayName": "Test Person", "phone": "+1 (555) 010-9999"}


def register(client, email, password):
    return api.post(client, "/api/account/register", body=registration(email, password))


def bearer(client, username, password):
    return api.token(client, username, password)


def test_an_account_is_opened_then_signed_in_to(client):
    r = api.ok(register(client, "New.Member@Example.com", "a-long-password"))
    # The name is the address in lower case, and the phone number is stored in
    # one form however it was typed.
    assert r["username"] == "new.member@example.com"
    assert r["phone"] == "+15550109999"
    assert r["member"] is True and r["moderator"] is False and r["admin"] is False
    assert r["phoneVerified"] is False
    # Signing in is not case sensitive about the address either.
    me = api.ok(api.get(client, "/api/me", token=bearer(client, "NEW.MEMBER@example.com", "a-long-password"),
                        extra={"Host": api.HOST}))
    assert me["username"] == "new.member@example.com"
    assert me["displayName"] == "Test Person"


def test_an_account_that_cannot_be_opened_says_why(client):
    assert register(client, "short@example.com", "short").status_code == 400
    assert register(client, "not-an-address", "a-long-password").status_code == 400
    assert register(client, demo_accounts.MEMBER, "a-long-password").status_code == 409


def test_a_wrong_password_signs_nobody_in(client):
    assert api.session(client, demo_accounts.MEMBER, "not-the-password") is None
    assert api.session(client, demo_accounts.MEMBER, demo_accounts.PASSWORD) is not None


def test_the_api_wants_a_token(client):
    assert client.get("/api/me").status_code == 401
    assert client.get("/api/me", headers={"Authorization": "Bearer not-a-token"}).status_code == 401
    # A session is for signing in. It is not a way into the API.
    cookie = api.session(client, demo_accounts.MEMBER, demo_accounts.PASSWORD)
    assert client.get("/api/me", headers={"Cookie": "CN1SESSION=" + cookie}).status_code == 401


def code(client, token):
    sent = api.ok(api.post(client, "/api/account/phone/start", token=token, extra={"Host": api.HOST}))
    # A test server sends no text message, so it says what the code was.
    return sent["demoCode"]


def verify(client, token, value):
    return api.post(client, "/api/account/phone/verify", token=token, body={"code": value},
                    extra={"Host": api.HOST})


def age(username, column="sent_at", value=None):
    """The wait between codes has passed: ``UPDATE phone_code``."""
    def run(s):
        if value is None:
            s.execute(sql("UPDATE phone_code SET " + column + " = " + column + " - 60000 WHERE username = :u"),
                      {"u": username})
        else:
            s.execute(sql("UPDATE phone_code SET " + column + " = :v WHERE username = :u"),
                      {"u": username, "v": value})
    api.within(run)


def test_a_phone_number_is_proved_with_the_code_that_was_sent(client):
    api.ok(register(client, "phone@example.com", "a-long-password"))
    token = bearer(client, "phone@example.com", "a-long-password")
    sent = api.ok(api.post(client, "/api/account/phone/start", token=token, extra={"Host": api.HOST}))
    sent_code = sent["demoCode"]
    assert sent_code is not None
    assert len(sent_code) == 6
    # A second code straight away is refused: each is a text message.
    assert api.post(client, "/api/account/phone/start", token=token,
                    extra={"Host": api.HOST}).status_code == 429
    wrong = "000001" if sent_code == "000000" else "000000"
    assert verify(client, token, wrong).status_code == 400
    assert api.ok(verify(client, token, sent_code))["phoneVerified"] is True
    # Used up: the same code is not good twice.
    assert verify(client, token, sent_code).status_code == 400


def test_a_code_stays_good_when_another_is_sent_after_it(client):
    """A second code is asked for when the first is slow to arrive, and the
    first may then arrive last. Both are good until the first one would have
    expired, and using either uses up both."""
    api.ok(register(client, "resend@example.com", "a-long-password"))
    token = bearer(client, "resend@example.com", "a-long-password")
    first = code(client, token)
    age("resend@example.com")
    second = code(client, token)
    assert api.ok(verify(client, token, first))["phoneVerified"] is True
    assert verify(client, token, second).status_code == 400
    # Once the first has expired it is no longer good, though the second is.
    third = code(client, token)
    age("resend@example.com")
    fourth = code(client, token)
    age("resend@example.com", "previous_expires_at", 1)
    if third != fourth:
        assert verify(client, token, third).status_code == 400
    assert verify(client, token, fourth).status_code == 200


def other(a, b):
    """A six-figure code that is neither of these."""
    i = 0
    while True:
        candidate = str(1000000 + i)[1:]
        if candidate != a and candidate != b:
            return candidate
        i += 1


def test_the_code_before_keeps_the_guesses_it_had_left(client):
    """Asking for another code does not give the one before a fresh set of
    guesses: it keeps what it had left."""
    api.ok(register(client, "budget@example.com", "a-long-password"))
    token = bearer(client, "budget@example.com", "a-long-password")
    first = code(client, token)
    # Four of the five guesses (PhoneVerification.MAX_ATTEMPTS) spent.
    for _ in range(4):
        assert verify(client, token, other(first, first)).status_code == 400
    age("budget@example.com")
    second = code(client, token)
    # The first code's last guess, spent on a wrong one.
    assert verify(client, token, other(first, second)).status_code == 400
    # Now the first is out of guesses, though the second is not.
    if first != second:
        assert verify(client, token, first).status_code == 400
    assert verify(client, token, second).status_code == 200
