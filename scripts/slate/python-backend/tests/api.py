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
"""``Api``: the steps most tests take -- making accounts, a service and a
provider with hours, calling the API as someone, and reading what came back.

The Java tests put a test JWT on a request (``People.asClient`` and its
siblings); ``headers`` mints the real access token the sign-in hands out
instead, and the account's own roles decide what it may do. ``tokens`` is the
whole sign-in, as the app does it.
"""
import base64
import hashlib
import itertools
import json
import time
from urllib.parse import parse_qs, urlparse

from slate import clock, db, ids, security, zones
from slate.account import accounts, demo_accounts
from slate.domain import Profile, ProviderService, Service, WorkingHours

PASSWORD = "a-long-password"
LOCATION = "loc-main"
DEMO_PASSWORD = demo_accounts.PASSWORD
CLIENT_ID = "slate-app"
LOOPBACK = "http://127.0.0.1/callback"
VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = base64.urlsafe_b64encode(hashlib.sha256(VERIFIER.encode()).digest()).decode().rstrip("=")
DAY = 86400000
_next = itertools.count(1)


def unique(stem):
    """``People.unique``."""
    return "%s%d-%d" % (stem, time.monotonic_ns() % 1000000000, next(_next))


def account(name, provider=False, owner=False):
    """``People.account``: an account of the test's own, so no test meets
    what another left."""
    username = unique(name) + "@test.example"
    s = db.session()
    try:
        accounts.create(s, username, PASSWORD, name, "+15550111", True, provider, owner, clock.wall())
        s.commit()
    finally:
        s.close()
    return username


def new_service(minutes):
    """``People.service``: a service with no notice, deposit or buffer."""
    s = db.session()
    try:
        row = Service(id=unique("svc-t"), name=unique("Service "), description="", category="Test",
                      minutes=minutes, price_cents=4000, buffer_before=0, buffer_after=0, providers_needed=1,
                      capacity=1, resource_kind="", online=0, min_notice_minutes=0, deposit_percent=0,
                      color="#888888", intake_prompt="", active=1, sort_order=1000)
        s.add(row)
        s.commit()
        s.refresh(row)
        s.expunge(row)
        return row
    finally:
        s.close()


def new_provider(service):
    """``People.provider``: a provider who offers ``service``, working nine
    to five at the main location every day."""
    username = account("Provider", provider=True)
    s = db.session()
    try:
        s.add(ProviderService(id=ids.next_id(), username=username, service_id=service.id))
        for day in range(1, 8):
            s.add(WorkingHours(id=ids.next_id(), username=username, location_id=LOCATION, weekday=day,
                               start_minute=9 * 60, end_minute=17 * 60))
        s.commit()
    finally:
        s.close()
    return username


def day_ahead(days):
    """``People.dayAhead``: the UTC date ``days`` from now, as text."""
    return zones.day_text(clock.wall() // DAY + days)


def days_ahead(days):
    """``People.daysAhead``: eleven o'clock UTC, ``days`` from now."""
    return (clock.wall() // DAY + days) * DAY + 11 * 3600000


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


def within(fn):
    """Calls ``fn(session)`` as a route's body would, and commits: a test
    that needs a step the API does not offer takes it through the service."""
    s = db.session()
    try:
        out = fn(s)
        s.commit()
        return out
    finally:
        s.close()
