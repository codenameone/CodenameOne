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
"""The passkey ceremonies, end to end, against a software authenticator:
registering one in a signed-in session, signing in with it, and what the
relying party refuses -- another origin, an answered challenge, a counter
that went back, no session, another user's credential."""
import hashlib
import json
import os

from sqlalchemy import select, text

import api
from bastion.domain import Passkey

ORIGIN = "http://bastion.test:8080"
RP_ID = "localhost"


def _cbor_head(major, n):
    if n < 24:
        return bytes([(major << 5) | n])
    if n < 256:
        return bytes([(major << 5) | 24, n])
    return bytes([(major << 5) | 25, n >> 8, n & 0xff])


def cbor(value):
    if isinstance(value, bool):
        raise ValueError("not needed")
    if isinstance(value, int):
        return _cbor_head(0, value) if value >= 0 else _cbor_head(1, -1 - value)
    if isinstance(value, bytes):
        return _cbor_head(2, len(value)) + value
    if isinstance(value, str):
        b = value.encode("utf-8")
        return _cbor_head(3, len(b)) + b
    if isinstance(value, dict):
        out = _cbor_head(5, len(value))
        for k, v in value.items():
            out += cbor(k) + cbor(v)
        return out
    raise ValueError(type(value))


class Authenticator:
    """One passkey: a P-256 key, a credential id, a counter."""

    def __init__(self, origin=ORIGIN):
        self.key = api.TestKeys()
        self.credential_id = os.urandom(16)
        self.count = 0
        self.origin = origin
        self.user_handle = None

    def _cose(self):
        point = self.key.public_key[-64:]
        return cbor({1: 2, 3: -7, -1: 1, -2: point[:32], -3: point[32:]})

    def create(self, options):
        self.user_handle = options["user"]["id"]
        client_data = json.dumps({"type": "webauthn.create", "challenge": options["challenge"],
                                  "origin": self.origin}).encode("utf-8")
        auth_data = hashlib.sha256(options["rp"]["id"].encode("utf-8")).digest() + bytes([0x45]) \
            + (0).to_bytes(4, "big") + bytes(16) + len(self.credential_id).to_bytes(2, "big") \
            + self.credential_id + self._cose()
        attestation = cbor({"fmt": "none", "attStmt": {}, "authData": auth_data})
        return {"id": api.b64(self.credential_id), "rawId": api.b64(self.credential_id), "type": "public-key",
                "response": {"clientDataJSON": api.b64(client_data), "attestationObject": api.b64(attestation),
                             "transports": ["internal"]}}

    def get(self, options, count=None):
        self.count = self.count + 1 if count is None else count
        client_data = json.dumps({"type": "webauthn.get", "challenge": options["challenge"],
                                  "origin": self.origin}).encode("utf-8")
        auth_data = hashlib.sha256(options["rpId"].encode("utf-8")).digest() + bytes([0x05]) \
            + self.count.to_bytes(4, "big")
        signature = self._der(auth_data + hashlib.sha256(client_data).digest())
        return {"id": api.b64(self.credential_id), "rawId": api.b64(self.credential_id), "type": "public-key",
                "response": {"clientDataJSON": api.b64(client_data), "authenticatorData": api.b64(auth_data),
                             "signature": api.b64(signature), "userHandle": self.user_handle}}

    def _der(self, data):
        from java.com.codename1.backend import Crypto
        return bytes(Crypto.sign("ES256", self.key.private_key, data))


def _json(r):
    return json.loads(r.get_data(as_text=True))


def _post(client, path, cookie=None, body=None):
    return client.post(path, data=json.dumps({} if body is None else body), content_type="application/json",
                       headers=api.with_cookie(cookie) if cookie else {})


def enrol(client, username, authenticator, label="Phone"):
    sess = api.session(client, username, api.PASSWORD)
    assert sess is not None
    options = _post(client, "/webauthn/register/options", sess)
    assert options.status_code == 200, api.text(options)
    answer = _post(client, "/webauthn/register", sess,
                   {"publicKey": {"credential": authenticator.create(_json(options)), "label": label}})
    assert answer.status_code == 200 and _json(answer)["success"] is True, api.text(answer)
    return sess


def sign_in(client, authenticator, count=None, mangle=None):
    options = _post(client, "/webauthn/authenticate/options")
    assert options.status_code == 200, api.text(options)
    cookie = api.cookie(options)
    assert cookie, "the options answer starts a session"
    answer = authenticator.get(_json(options), count)
    if mangle is not None:
        mangle(answer)
    return _post(client, "/login/webauthn", cookie, answer), cookie


def events(actor, action):
    return api.tx(lambda s: int(s.execute(text("SELECT COUNT(*) FROM audit_event WHERE actor = :a AND action = :b"),
                                          {"a": actor, "b": action}).scalar()))


def test_a_passkey_registered_in_a_session_signs_in_with_a_verified_amr(client):
    user = api.register(client, "wa-flow@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, user, a)
    assert events(user, "PASSKEY_ADDED") == 1
    r, _ = sign_in(client, a)
    assert r.status_code == 200 and _json(r)["authenticated"] is True, api.text(r)
    t = api.exchange(client, api.cookie(r))["access_token"]
    from bastion import security
    assert security.claims_of(t)["amr"] == ["hwk", "user", "mfa"]
    listed = api.parse(api.get(client, "/api/account/passkeys", t))
    assert [p["label"] for p in listed] == ["Phone"]
    # The account now signs in with its passkey, not its password.
    assert api.password(client, user, api.PASSWORD).status_code == 403


def test_a_ceremony_from_another_origin_is_refused(client):
    user = api.register(client, "wa-origin@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, user, a)
    a.origin = "http://attacker.example"
    r, _ = sign_in(client, a)
    assert r.status_code == 401


def test_a_challenge_is_answered_once(client):
    user = api.register(client, "wa-replay@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, user, a)
    options = _post(client, "/webauthn/authenticate/options")
    cookie = api.cookie(options)
    answer = a.get(_json(options))
    assert _post(client, "/login/webauthn", cookie, answer).status_code == 200
    assert _post(client, "/login/webauthn", cookie, answer).status_code == 401


def test_a_counter_that_goes_back_is_refused(client):
    user = api.register(client, "wa-counter@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, user, a)
    assert sign_in(client, a, count=5)[0].status_code == 200
    assert sign_in(client, a, count=5)[0].status_code == 401
    assert sign_in(client, a, count=4)[0].status_code == 401
    assert sign_in(client, a, count=6)[0].status_code == 200
    assert api.tx(lambda s: s.scalars(select(Passkey.sign_count)).first()) == 6


def test_a_bad_signature_is_refused(client):
    user = api.register(client, "wa-sig@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, user, a)

    def other_key(answer):
        answer["response"]["signature"] = api.b64(Authenticator()._der(b"something else"))

    assert sign_in(client, a, mangle=other_key)[0].status_code == 401


def test_managing_passkeys_takes_a_session(client):
    assert _post(client, "/webauthn/register/options").status_code == 403
    assert _post(client, "/webauthn/register", None, {"id": "x"}).status_code == 403
    assert client.delete("/webauthn/register/AAAA").status_code == 403


def test_a_registration_answers_only_its_own_challenge(client):
    user = api.register(client, "wa-nochallenge@bastion.test", api.PASSWORD)
    sess = api.session(client, user, api.PASSWORD)
    options = _json(_post(client, "/webauthn/register/options", sess))
    answer = Authenticator().create(dict(options, challenge=api.b64(os.urandom(32))))
    r = _post(client, "/webauthn/register", sess, answer)
    assert r.status_code == 400 and _json(r) == {"success": False, "error": "challenge_mismatch"}, api.text(r)


def test_only_the_owner_removes_a_passkey(client):
    owner = api.register(client, "wa-owner@bastion.test", api.PASSWORD)
    other = api.register(client, "wa-other@bastion.test", api.PASSWORD)
    a = Authenticator()
    enrol(client, owner, a)
    theirs = api.session(client, other, api.PASSWORD)
    path = "/webauthn/register/" + api.b64(a.credential_id)
    assert client.delete(path, headers=api.with_cookie(theirs)).status_code == 404
    signed, _ = sign_in(client, a)
    mine = api.cookie(signed)
    assert client.delete(path, headers=api.with_cookie(mine)).status_code == 204
    assert events(owner, "PASSKEY_REMOVED") == 1
    assert sign_in(client, a)[0].status_code == 401
