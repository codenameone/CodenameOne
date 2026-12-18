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
"""The sign-in, installed and web: the code that comes back through this
server, and what keeps another site out of it.

Skirmish's Java tests have no test of their own for this (their server's sign-in
is the app kit's ``AccountSecurity``, tested there); these are Lingo's
``WebSignInTest``, which runs against the same ``AccountSecurity``, kept
because this server's ``security.py`` is its own Python. They run with the issuer ``http://localhost`` (``conftest``), the
host the test client sends, so ``HOST`` is that address and the two
issuer tests are about what an issuer pins.
"""
from urllib.parse import parse_qs, urlparse

from api import CHALLENGE, CLIENT_ID, DEMO_PASSWORD, PLAYER, VERIFIER, session, token

from skirmish import security

HOST = "localhost"
ROOT = "http://" + HOST
HERE = ROOT + security.WEB_REDIRECT_PATH


def _authorize(client, cookie, redirect):
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": CLIENT_ID, "redirect_uri": redirect, "scope": "openid profile",
        "state": "s-web", "code_challenge": CHALLENGE, "code_challenge_method": "S256"},
        headers={"Cookie": "CN1SESSION=" + cookie})
    return r.headers.get("Location") if r.status_code in (301, 302, 303) else None


def _login(client, password=DEMO_PASSWORD, origin=None):
    return client.post("/login", data={"username": PLAYER, "password": password},
                       headers={"Origin": origin} if origin else {})


def _cookie(response):
    for value in response.headers.getlist("Set-Cookie"):
        if value.startswith("CN1SESSION=") and not value.startswith("CN1SESSION=;"):
            return value
    return None


def _code_tokens(client, location):
    answer = client.get(location[len(ROOT):])
    assert answer.status_code == 200
    assert answer.get_json()["state"] == "s-web"
    code = answer.get_json()["code"]
    r = client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code, "redirect_uri": HERE,
                                           "code_verifier": VERIFIER, "client_id": CLIENT_ID})
    assert r.status_code == 200, r.get_data(as_text=True)
    return r.get_json()


def test_the_password_is_answered_with_a_status(client):
    accepted = _login(client)
    # Not a redirect: a browser would follow one and report the page at its end.
    assert accepted.status_code == 200 and "Location" not in accepted.headers
    assert _cookie(accepted) is not None
    refused = _login(client, "not-the-password")
    assert refused.status_code == 401 and "Location" not in refused.headers
    assert _cookie(refused) is None


def test_the_code_comes_back_through_this_server(client):
    location = _authorize(client, session(client, PLAYER, DEMO_PASSWORD), HERE)
    assert location is not None and location.startswith(HERE + "?"), location
    tokens = _code_tokens(client, location)
    assert client.get("/api/me", headers={"Authorization": "Bearer " + tokens["access_token"]}).status_code == 200


def test_a_code_is_never_sent_to_another_server(client):
    cookie = session(client, PLAYER, DEMO_PASSWORD)
    # Same path, somebody else's server: the address has to be this one.
    elsewhere = _authorize(client, cookie, "http://attacker.example" + security.WEB_REDIRECT_PATH)
    assert elsewhere is None or "attacker.example" not in elsewhere, elsewhere
    other_path = _authorize(client, cookie, ROOT + "/somewhere/else")
    assert other_path is None or "code=" not in other_path, other_path


def test_the_installed_app_still_signs_in_its_own_way(client):
    assert token(client, PLAYER, DEMO_PASSWORD)


def test_the_code_page_says_when_there_is_no_code(client):
    r = client.get(security.WEB_REDIRECT_PATH + "?error=access_denied&state=s-web")
    assert r.status_code == 400
    assert r.get_json()["error"] == "access_denied"


def test_a_sign_in_another_site_submitted_is_refused(client):
    forged = _login(client, origin="http://attacker.example")
    assert forged.status_code == 403 and _cookie(forged) is None
    # A page in a sandboxed frame, or opened from a file.
    assert _login(client, origin="null").status_code == 403
    # The same name on another port or scheme is another site.
    assert _login(client, origin="https://" + HOST).status_code == 403
    assert _login(client, origin="http://localhost:9090").status_code == 403
    # The rest of what changes something on this chain is held to it too.
    assert client.post("/oauth2/token", data={"grant_type": "authorization_code"},
                       headers={"Origin": "http://attacker.example"}).status_code == 403
    assert client.post("/logout", headers={"Origin": "http://attacker.example"}).status_code == 403


def test_a_sign_in_from_this_servers_own_page_is_accepted(client):
    # A browser spells the host in lower case; the comparison does not care.
    own = _login(client, origin="HTTP://LOCALHOST")
    assert own.status_code == 200 and _cookie(own) is not None
    # And the installed app, which is not a browser and names no origin.
    assert session(client, PLAYER, DEMO_PASSWORD) is not None


def test_the_origin_is_held_to_the_issuer_when_one_is_configured(client):
    # The request arrives at another address; with an issuer that address
    # is never consulted, so the issuer's origin is the one accepted.
    assert client.post("/login", data={"username": PLAYER, "password": DEMO_PASSWORD},
                       headers={"Host": "skirmish.example", "Origin": "http://skirmish.example"}).status_code == 403
    assert client.post("/login", data={"username": PLAYER, "password": DEMO_PASSWORD},
                       headers={"Host": "skirmish.example", "Origin": ROOT}).status_code == 200


def test_the_session_cookie_is_not_sent_from_other_sites_or_read_by_scripts(client):
    header = _cookie(_login(client))
    assert header is not None
    assert "HttpOnly" in header, header
    assert "SameSite=Lax" in header or "SameSite=Strict" in header, header


def test_the_session_ends_when_the_app_has_its_tokens(client):
    cookie = session(client, PLAYER, DEMO_PASSWORD)
    location = _authorize(client, cookie, HERE)
    assert "code=" in location, location
    tokens = _code_tokens(client, location)
    # Asking nicely does not end it: only a POST does.
    client.get("/logout", headers={"Cookie": "CN1SESSION=" + cookie})
    assert "code=" in _authorize(client, cookie, HERE)
    ended = client.post("/logout", headers={"Origin": ROOT, "Cookie": "CN1SESSION=" + cookie})
    assert ended.status_code == 204 and "Location" not in ended.headers
    # The cookie earns no more codes...
    after = _authorize(client, cookie, HERE)
    assert after is None or "code=" not in after, after
    # ...and the tokens it earned are untouched.
    assert client.get("/api/me", headers={"Authorization": "Bearer " + tokens["access_token"]}).status_code == 200
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": CLIENT_ID,
                                              "refresh_token": tokens["refresh_token"]}).status_code == 200


def test_the_code_page_is_data_and_nothing_else(client):
    page = client.get(security.WEB_REDIRECT_PATH + "?code=%3Cscript%3Ealert(1)%3C/script%3E&state=s")
    assert page.status_code == 200
    assert page.headers["Content-Type"].startswith("application/json"), page.headers["Content-Type"]
    assert page.headers["X-Content-Type-Options"] == "nosniff"
    assert page.headers["Cache-Control"] == "no-store"


def test_an_issuer_is_the_only_web_address_when_one_is_configured(client):
    cookie = session(client, PLAYER, DEMO_PASSWORD)
    # The issuer's own code page is accepted, and so is the app's loopback...
    assert "code=" in _authorize(client, cookie, HERE)
    assert "code=" in _authorize(client, cookie, security.LOOPBACK_REDIRECT)
    # ...but not the address a request happened to arrive at.
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": CLIENT_ID, "redirect_uri": "http://skirmish.example/signin/code",
        "scope": "openid profile", "state": "s", "code_challenge": CHALLENGE, "code_challenge_method": "S256"},
        headers={"Host": "skirmish.example", "Cookie": "CN1SESSION=" + cookie})
    assert "code=" not in r.headers.get("Location", "")
    assert parse_qs(urlparse(r.headers.get("Location", "")).query).get("code") is None
