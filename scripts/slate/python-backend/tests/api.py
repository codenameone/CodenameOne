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
"""``Api``: the steps most tests take -- making a player, calling the API as
them, and reading what came back.

The Java tests put a test JWT on a request; ``headers`` mints the real
access token the sign-in hands out instead. ``tokens`` is the whole
sign-in, as the app does it.
"""
import base64
import hashlib
import json
from urllib.parse import parse_qs, urlparse

from slate import db, security
from slate.account import accounts, demo_accounts
from slate.domain import Profile

PASSWORD = "a-long-password"
PLAYER = demo_accounts.PLAYER
DEMO_PASSWORD = demo_accounts.PASSWORD
CLIENT_ID = "slate-app"
LOOPBACK = "http://127.0.0.1/callback"
VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = base64.urlsafe_b64encode(hashlib.sha256(VERIFIER.encode()).digest()).decode().rstrip("=")


def player(name):
    """A fresh player of the test's own, registered through the service, so
    no test meets what another left."""
    s = db.session()
    try:
        username = accounts.register(s, {"email": name + "@test.example", "password": PASSWORD,
                                         "displayName": name})["username"]
        s.commit()
        return username
    finally:
        s.close()


def profile(username):
    """``Accounts.profile``: the stored row, read in a session of its own."""
    s = db.session()
    try:
        p = s.get(Profile, username)
        s.expunge(p)
        return p
    finally:
        s.close()


def headers(username):
    return {"Authorization": "Bearer " + security.access_token(username, "openid profile")}


def bearer(token):
    return {"Authorization": "Bearer " + token}


def get(client, path, who=None, token=None):
    return client.get(path, headers=bearer(token) if token else headers(who) if who else {})


def send(client, method, path, who=None, body=None, token=None):
    return client.open(path, method=method, data=json.dumps(body) if body is not None else "",
                       content_type="application/json",
                       headers=bearer(token) if token else headers(who) if who else {})


def post(client, path, who=None, body=None, token=None):
    return send(client, "POST", path, who, body, token)


def ok(response):
    assert response.status_code == 200, (response.status_code, response.get_data(as_text=True))
    return json.loads(response.get_data(as_text=True))


def status_of(response):
    return response.status_code


def session(client, username, password):
    """The ``CN1SESSION`` cookie of a sign-in, None when it is refused."""
    r = client.post("/login", data={"username": username, "password": password})
    if r.status_code != 200:
        return None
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
        headers={"Cookie": "CN1SESSION=" + cookie})
    assert r.status_code == 302, r.status_code
    code = parse_qs(urlparse(r.headers["Location"]).query)["code"][0]
    answer = client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code,
                                                "redirect_uri": LOOPBACK, "code_verifier": VERIFIER,
                                                "client_id": CLIENT_ID})
    return json.loads(answer.get_data(as_text=True))


def token(client, username, password):
    return tokens(client, username, password)["access_token"]


def service(fn):
    """Calls ``fn(session)`` as an admin route's body would, and commits:
    the console's routes are slice (c), so a test that needs an operator's
    step takes it through the service the route calls."""
    s = db.session()
    try:
        out = fn(s)
        s.commit()
        return out
    finally:
        s.close()
