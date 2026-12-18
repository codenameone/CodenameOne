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
"""``AuthTest``: registering, signing in, the lockout, step-up, the
authenticator app and passkeys."""
import json
import time

from sqlalchemy import text

from java.com.codename1.security import Base32, Otp

import api
from bastion import clock
from bastion.audit import audit
from bastion.domain import Passkey
from bastion.ledger import ledger

PASSWORD = "correct horse battery"


def call(client, method, path, token=None, body=None):
    if method == "GET":
        return api.get(client, path, token)
    return api.post(client, path, token, "{}" if body is None else body)


def events(actor, action):
    return api.tx(lambda s: int(s.execute(text("SELECT COUNT(*) FROM audit_event WHERE actor = :a AND action = :b"),
                                          {"a": actor, "b": action}).scalar()))


def totp(secret, offset_millis):
    return str(Otp.totp(Base32.decode(secret), int(time.time() * 1000) + offset_millis, 30, 6, "SHA1"))


def mfa(client, code, pending):
    return client.post("/login/mfa", data={"code": code}, headers=api.with_cookie(pending))


def intact():
    return api.tx(audit.verify) == []


def test_sign_in_gives_short_tokens_that_read_the_account(client):
    user = api.register(client, "auth-token@bastion.test", PASSWORD)
    tokens = api.tokens(client, user, PASSWORD)
    assert isinstance(tokens.get("refresh_token"), str), "a refresh token"
    assert tokens["expires_in"] <= 300, "five minutes"
    me = call(client, "GET", "/api/me", tokens["access_token"])
    assert me.status_code == 200
    assert api.parse(me)["username"] == user
    assert me.headers.get("X-Frame-Options") == "DENY"
    assert me.headers.get("X-Content-Type-Options") == "nosniff"
    assert "no-store" in me.headers.get("Cache-Control")
    assert me.headers.get("Content-Security-Policy") is not None
    assert events(user, "SIGNIN") == 1
    assert call(client, "GET", "/api/me").status_code == 401


def test_registering_opens_a_checking_account(client):
    user = api.register(client, "Auth-Open@Bastion.test", PASSWORD)
    held = api.tx(lambda s: [(a.kind, a.asset, a.balance) for a in ledger.accounts_of(s, "auth-open@bastion.test")])
    assert len(held) == 1, "the address is stored folded: " + user
    assert held[0] == (ledger.CHECKING, "USD", 0)
    assert events("auth-open@bastion.test", "REGISTERED") == 1
    # Once only.
    assert call(client, "POST", "/api/account/register", None, json.dumps(
        {"email": "auth-open@bastion.test", "password": PASSWORD, "displayName": "Again"})).status_code == 409


def test_weak_passwords_are_refused(client):
    assert call(client, "POST", "/api/account/register", None, json.dumps(
        {"email": "auth-weak@bastion.test", "password": "eleven-char", "displayName": "Weak"})).status_code == 400
    assert call(client, "POST", "/api/account/register", None, json.dumps(
        {"email": "auth-weak@bastion.test", "password": "auth-weak@bastion.test",
         "displayName": "Weak"})).status_code == 400


def test_wrong_passwords_are_audited_and_lock_the_account(client):
    user = api.register(client, "auth-lock@bastion.test", PASSWORD)
    for _ in range(5):
        assert api.password(client, user, "not the password!").status_code == 401
    assert events(user, "SIGNIN_FAILED") == 5
    assert events(user, "ACCOUNT_LOCKED") == 1
    # Locked: the right password is not even looked at.
    assert api.password(client, user, PASSWORD).status_code == 423
    assert events(user, "SIGNIN_LOCKED") == 1
    # A name nobody has is recorded, and counts against nothing.
    assert api.password(client, "nobody@bastion.test", "whatever it is").status_code == 401
    assert intact(), "the chain holds"


def test_password_changes_are_rate_limited(client):
    user = api.register(client, "auth-limit@bastion.test", PASSWORD)
    token = api.token(client, user, PASSWORD)
    wrong = json.dumps({"current": "guess guess guess", "replacement": "a new long password"})
    # The current password is held to the sign-in lockout: five wrong ones
    # lock the account, and then even the right one is refused.
    right = json.dumps({"current": PASSWORD, "replacement": "a new long password"})
    for i in range(10):
        assert call(client, "POST", "/api/account/password", token, right if i == 7 else wrong).status_code \
            == (403 if i < 5 else 423), i
    assert call(client, "POST", "/api/account/password", token, wrong).status_code == 429
    assert events(user, "PASSWORD_CHANGE_REFUSED") == 10


def test_password_change_works_and_is_audited(client):
    user = api.register(client, "auth-change@bastion.test", PASSWORD)
    token = api.token(client, user, PASSWORD)
    assert call(client, "POST", "/api/account/password", token, json.dumps(
        {"current": PASSWORD, "replacement": "a new long password"})).status_code == 200
    assert events(user, "PASSWORD_CHANGED") == 1
    assert api.session(client, user, PASSWORD) is None
    assert api.session(client, user, "a new long password") is not None


def test_an_authenticator_app_makes_the_password_not_enough(client):
    user = api.register(client, "auth-totp@bastion.test", PASSWORD)
    token = api.token(client, user, PASSWORD)
    # A password-only sign-in, however fresh, enrols an app only with the
    # password: a stolen token must not put the thief's app on.
    assert call(client, "POST", "/api/account/mfa/totp", token).status_code == 403
    assert call(client, "POST", "/api/account/mfa/totp", token,
                json.dumps({"password": "not the password"})).status_code == 403
    assert events(user, "TOTP_REFUSED") == 2
    with_password = json.dumps({"password": PASSWORD})
    started = call(client, "POST", "/api/account/mfa/totp", token, with_password)
    assert started.status_code == 200
    secret = api.parse(started)["secret"]
    # The confirmation takes the password too: without it a good code is refused.
    assert call(client, "POST", "/api/account/mfa/totp/confirm", token,
                json.dumps({"code": totp(secret, 0)})).status_code == 403
    assert call(client, "POST", "/api/account/mfa/totp/confirm", token,
                json.dumps({"code": "000000", "password": PASSWORD})).status_code == 400
    confirmed = call(client, "POST", "/api/account/mfa/totp/confirm", token,
                     json.dumps({"code": totp(secret, 0), "password": PASSWORD}))
    assert confirmed.status_code == 200, api.text(confirmed)
    assert len(api.parse(confirmed)["codes"]) == 10
    assert events(user, "TOTP_ENROLLED") == 1
    # Starting over would turn the second factor off: refused.
    assert call(client, "POST", "/api/account/mfa/totp", token, with_password).status_code == 409
    # The password alone: accepted, held back, and not signed in.
    first = api.password(client, user, PASSWORD)
    assert first.status_code == 302
    assert "/login/mfa" in first.headers["Location"], first.headers["Location"]
    pending = api.cookie(first)
    assert pending is not None
    assert api.code(client, pending) is None, "no code for a password alone"
    before = events(user, "SIGNIN")
    # A wrong code is recorded and signs nobody in.
    assert mfa(client, "123456", pending).status_code == 302
    # The next step's code: the one confirmed is used up.
    second = mfa(client, totp(secret, 30000), pending)
    assert second.status_code == 200, api.text(second)
    sess = api.cookie(second)
    tokens = api.exchange(client, sess or pending)
    assert isinstance(tokens.get("access_token"), str)
    assert events(user, "SIGNIN") == before + 1
    me = api.parse(call(client, "GET", "/api/me", tokens["access_token"]))
    assert me["totpEnabled"] is True
    assert intact()


def test_the_step_up_password_is_held_to_the_lockout(client):
    user = api.register(client, "auth-stepup@bastion.test", PASSWORD)
    token = api.token(client, user, PASSWORD)
    right = json.dumps({"password": PASSWORD})
    wrong = json.dumps({"password": "not the password"})
    # No password yet is a client that has not asked: never counted.
    for _ in range(6):
        assert call(client, "POST", "/api/account/mfa/totp", token).status_code == 403
    for _ in range(4):
        assert api.password(client, user, "not the password!").status_code == 401
    # A right one wipes the four the form counted.
    assert call(client, "POST", "/api/account/mfa/totp", token, right).status_code == 200
    for _ in range(4):
        assert api.password(client, user, "not the password!").status_code == 401
    assert api.password(client, user, PASSWORD).status_code != 423, "not locked"
    # A wrong one counts with the form's, and the lock then holds here too.
    assert call(client, "POST", "/api/account/mfa/totp", token, wrong).status_code == 403
    for _ in range(4):
        assert api.password(client, user, "not the password!").status_code == 401
    assert events(user, "ACCOUNT_LOCKED") == 1
    locked = call(client, "POST", "/api/account/mfa/totp", token, right)
    assert locked.status_code == 423
    assert "account-locked" in api.text(locked), api.text(locked)


def enrol_passkey(user, key_id):
    """Gives ``user`` a passkey the way a registration ceremony stores one;
    the ceremony itself needs an authenticator, which a test does not have."""
    credential = api.b64(bytes([key_id, 9, 8, 7, 6, 5, 4, 3, 2, 1]))

    def run(s):
        s.add(Passkey(id=credential, username=user, label="Test key", public_key=api.b64(b"\x01"), sign_count=0,
                      created=clock.wall(), last_used=0))
    api.tx(run)


def test_a_passkey_retires_the_password(client):
    user = api.register(client, "auth-passkey-only@bastion.test", PASSWORD)
    assert api.password(client, user, PASSWORD).status_code == 200
    enrol_passkey(user, 41)
    refused = events(user, "SIGNIN_REFUSED")
    answer = api.password(client, user, PASSWORD)
    assert answer.status_code == 403
    assert '"stronger":"passkey"' in api.text(answer), api.text(answer)
    c = api.cookie(answer)
    assert c is None or api.code(client, c) is None, "no code without the passkey"
    assert events(user, "SIGNIN_REFUSED") == refused + 1
    # Refused before the password is looked at: a wrong one is not counted.
    assert api.password(client, user, "not the password").status_code == 403
    assert intact()


def test_a_passkey_account_recovers_only_with_a_recovery_code(client):
    user = api.register(client, "auth-passkey-recovery@bastion.test", PASSWORD)
    token = api.token(client, user, PASSWORD)
    with_password = json.dumps({"password": PASSWORD})
    secret = api.parse(call(client, "POST", "/api/account/mfa/totp", token, with_password))["secret"]
    confirmed = call(client, "POST", "/api/account/mfa/totp/confirm", token,
                     json.dumps({"code": totp(secret, 0), "password": PASSWORD}))
    assert confirmed.status_code == 200, api.text(confirmed)
    codes = api.parse(confirmed)["codes"]
    enrol_passkey(user, 42)
    # The password is still taken, on the way to the code step...
    first = api.password(client, user, PASSWORD)
    assert first.status_code == 302
    pending = api.cookie(first)
    # ...where the authenticator app's code no longer signs in.
    app = mfa(client, totp(secret, 30000), pending)
    assert app.status_code == 403
    assert '"recovery":true' in api.text(app), api.text(app)
    assert api.code(client, pending) is None, "an app code is not the passkey"
    # A recovery code is the documented way back.
    recovered = mfa(client, codes[0], pending)
    assert recovered.status_code == 200, api.text(recovered)
    sess = api.cookie(recovered)
    assert isinstance(api.exchange(client, sess or pending).get("access_token"), str)
    assert events(user, "SIGNIN_REFUSED") == 1
    assert intact()
