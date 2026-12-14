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
"""``Calls``, ``People`` and ``SignIn`` of the Java tests: the steps most tests
take -- making people, calling the API as someone, and reading what came back.

The Java tests put a test JWT with stated authorities on a request
(``People.asMember`` and its siblings); ``headers`` mints the real access token
the sign-in hands out instead, and the account's own roles decide what it may
do. ``tokens`` is the whole sign-in, as the app does it.
"""
import base64
import hashlib
import itertools
import json
import time
from urllib.parse import parse_qs, urlparse

from plaza import db, security
from plaza.account import accounts, demo_accounts

PASSWORD = "a-long-password"
DEMO_PASSWORD = demo_accounts.PASSWORD
CLIENT_ID = security.CLIENT_ID
LOOPBACK = security.LOOPBACK_REDIRECT
VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = base64.urlsafe_b64encode(hashlib.sha256(VERIFIER.encode()).digest()).decode().rstrip("=")
HOST = "plaza.test:8080"
_next = itertools.count(1)


def unique(stem):
    """A name no other test has used."""
    return "%s%d-%d" % (stem, time.monotonic_ns() % 1000000000, next(_next))


def _open(name, moderator):
    s = db.session()
    try:
        username = accounts.register(s, {"email": name + "@test.example", "password": PASSWORD,
                                         "displayName": name, "phone": "+15550111"})["username"]
        accounts.mark_phone_verified(s, username)
        if moderator:
            accounts.set_roles(s, demo_accounts.ADMIN, username, True, False)
        s.commit()
        return username
    finally:
        s.close()


def member(name):
    """``People.member``: an account whose phone number is already proved."""
    return _open(name, False)


def moderator(name):
    return _open(name, True)


def admin(name):
    username = _open(name, False)
    within(lambda s: accounts.set_roles(s, demo_accounts.ADMIN, username, False, True))
    return username


def within(fn):
    """Calls ``fn(session)`` as a route's body would, and commits."""
    s = db.session()
    try:
        out = fn(s)
        s.commit()
        return out
    finally:
        s.close()


def headers(username):
    return {"Authorization": "Bearer " + security.access_token(username, "openid profile")}


def bearer(token):
    return {"Authorization": "Bearer " + token}


def _who(who, token):
    return bearer(token) if token else headers(who) if who else {}


def send(client, method, path, who=None, body=None, token=None, extra=None):
    h = _who(who, token)
    if extra:
        h.update(extra)
    return client.open(path, method=method, data=json.dumps(body) if body is not None else "",
                       content_type="application/json", headers=h)


def get(client, path, who=None, token=None, extra=None):
    h = _who(who, token)
    if extra:
        h.update(extra)
    return client.get(path, headers=h)


def post(client, path, who=None, body=None, token=None, extra=None):
    return send(client, "POST", path, who, body, token, extra)


def put(client, path, who=None, body=None, token=None):
    return send(client, "PUT", path, who, body, token)


def delete(client, path, who=None, body=None, token=None):
    return send(client, "DELETE", path, who, body, token)


def text(response):
    return response.get_data(as_text=True)


def parse(response):
    return json.loads(text(response))


def ok(response):
    """``Calls.json``: the object a request that succeeds answers with."""
    assert response.status_code == 200, (response.status_code, text(response))
    return parse(response)


def status_of(response):
    return response.status_code


def session(client, username, password):
    """The ``CN1SESSION`` cookie of a sign-in, None when it is refused."""
    r = client.post("/login", data={"username": username, "password": password}, headers={"Host": HOST})
    for value in r.headers.getlist("Set-Cookie"):
        if value.startswith("CN1SESSION="):
            return value.split(";")[0][len("CN1SESSION="):]
    return None


def tokens(client, username, password):
    """The installed app's sign-in: password, code with PKCE, tokens."""
    cookie = session(client, username, password)
    assert cookie is not None, "could not sign in as " + username
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": CLIENT_ID, "redirect_uri": LOOPBACK, "scope": "openid profile",
        "state": "s-1", "nonce": "n-1", "code_challenge": CHALLENGE, "code_challenge_method": "S256"},
        headers={"Cookie": "CN1SESSION=" + cookie, "Host": HOST})
    assert r.status_code == 302, r.status_code
    code = parse_qs(urlparse(r.headers["Location"]).query)["code"][0]
    answer = client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code,
                                                "redirect_uri": LOOPBACK, "code_verifier": VERIFIER,
                                                "client_id": CLIENT_ID}, headers={"Host": HOST})
    return json.loads(text(answer))


def token(client, username, password):
    return tokens(client, username, password)["access_token"]
