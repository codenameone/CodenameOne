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

"""``WebSignInTest``: the web build's sign-in, which returns its code
through this server, and the checks that keep another site out of it.

The Java tests reach the server as ``parley.test:8080`` and let the request's
Host name it. Here the issuer is fixed (``conftest.py``: tokens are minted
outside a request), and with an issuer the address a request arrived at is
never consulted, so the server's address is the issuer, ``localhost``."""
import json
from urllib.parse import quote, urlparse

import api
from api import ok
from parley import config, security
from parley.account import demo_accounts

D = demo_accounts
HOST = "localhost"
ORIGIN = "http://" + HOST
HERE = ORIGIN + security.WEB_REDIRECT_PATH
CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
VERIFIER = api.VERIFIER


def _form(client, path, origin=None, cookie=None, **fields):
    headers = {}
    if origin is not None:
        headers["Origin"] = origin
    if cookie is not None:
        headers["Cookie"] = "CN1SESSION=" + cookie
    return client.post(path, data=fields, headers=headers)


def _login(client, origin=None, password=D.PASSWORD):
    return _form(client, "/login", origin, username=D.ALICE, password=password)


def _cookie(response):
    for value in response.headers.getlist("Set-Cookie"):
        if value.startswith("CN1SESSION="):
            return value.split(";")[0][len("CN1SESSION="):] or None
    return None


def _authorize(client, session, redirect):
    r = client.get("/oauth2/authorize?response_type=code&client_id=" + api.CLIENT_ID + "&redirect_uri="
                   + quote(redirect, safe="") + "&scope=openid%20profile&state=s-web&code_challenge="
                   + CHALLENGE + "&code_challenge_method=S256", headers={"Cookie": "CN1SESSION=" + session})
    return r.headers.get("Location") if r.status_code in (301, 302, 303, 307, 308) else None


def _path_of(location):
    u = urlparse(location)
    return u.path + "?" + u.query


def _code_from(client, session):
    location = _authorize(client, session, HERE)
    assert location is not None and "code=" in location, location
    answer = client.get(_path_of(location))
    return json.loads(answer.get_data(as_text=True))["code"]


def _exchange(client, code):
    return client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code,
                                              "redirect_uri": HERE, "code_verifier": VERIFIER,
                                              "client_id": api.CLIENT_ID})


def test_the_password_is_answered_with_a_status(client):
    accepted = _login(client)
    assert accepted.status_code == 200
    # Not a redirect: a browser would follow one and report the page at its end.
    assert accepted.headers.get("Location") is None
    assert _cookie(accepted) is not None
    refused = _login(client, password="not-the-password")
    assert refused.status_code == 401
    assert refused.headers.get("Location") is None
    assert _cookie(refused) is None


def test_the_code_comes_back_through_this_server(client):
    session = api.session(client, D.ALICE, D.PASSWORD)
    location = _authorize(client, session, HERE)
    assert location is not None
    assert location.startswith(HERE + "?"), location
    # What the browser does next, and what the app reads.
    answer = client.get(_path_of(location))
    assert answer.status_code == 200
    body = json.loads(answer.get_data(as_text=True))
    assert body["state"] == "s-web"
    code = body["code"]
    assert code is not None
    tokens = _exchange(client, code)
    assert tokens.status_code == 200
    token = json.loads(tokens.get_data(as_text=True))["access_token"]
    assert token is not None
    assert client.get("/api/me", headers=api.bearer(token)).status_code == 200


def test_a_code_is_never_sent_to_another_server(client):
    session = api.session(client, D.ALICE, D.PASSWORD)
    # Same path, somebody else's server: the address has to be this one.
    elsewhere = _authorize(client, session, "http://attacker.example" + security.WEB_REDIRECT_PATH)
    assert elsewhere is None or "attacker.example" not in elsewhere, str(elsewhere)
    other_path = _authorize(client, session, ORIGIN + "/somewhere/else")
    assert other_path is None or "code=" not in other_path, str(other_path)


def test_the_installed_app_still_signs_in_its_own_way(client):
    assert api.token(client, D.ALICE, D.PASSWORD) is not None


def test_the_code_page_says_when_there_is_no_code(client):
    r = client.get(security.WEB_REDIRECT_PATH + "?error=access_denied&state=s-web")
    assert r.status_code == 400
    assert json.loads(r.get_data(as_text=True))["error"] == "access_denied"


def test_a_sign_in_another_site_submitted_is_refused(client):
    forged = _login(client, "http://attacker.example")
    assert forged.status_code == 403
    assert _cookie(forged) is None
    # A page in a sandboxed frame, or opened from a file.
    assert _login(client, "null").status_code == 403
    # The same name on another port or scheme is another site.
    assert _login(client, "https://" + HOST).status_code == 403
    assert _login(client, ORIGIN + ":9090").status_code == 403
    # The rest of what changes something on this chain is held to it too.
    assert _form(client, "/oauth2/token", "http://attacker.example", grant_type="authorization_code").status_code == 403
    assert _form(client, "/logout", "http://attacker.example").status_code == 403


def test_a_sign_in_from_this_servers_own_page_is_accepted(client):
    # A browser spells the host in lower case; the comparison does not care.
    own = _login(client, "HTTP://LOCALHOST")
    assert own.status_code == 200
    assert _cookie(own) is not None
    # And the installed app, which is not a browser and names no origin.
    assert api.session(client, D.ALICE, D.PASSWORD) is not None


def _refusal(app, issuer, origin):
    config.set_for_tests("cn1.security.authorizationserver.issuer", issuer)
    try:
        with app.test_request_context("/login", method="POST", headers={"Origin": origin}):
            return security._same_origin_refusal()
    finally:
        config.set_for_tests("cn1.security.authorizationserver.issuer", "http://localhost")


def test_the_origin_is_held_to_the_issuer_when_one_is_configured(app):
    assert _refusal(app, "https://parley.example", "https://parley.example") is None
    assert _refusal(app, "https://parley.example/auth", "https://PARLEY.example") is None
    assert _refusal(app, "https://parley.example", "https://parley.example.attacker.example") is not None
    assert _refusal(app, "https://parley.example", "http://parley.example") is not None
    assert _refusal(app, "https://parley.example", "https://parley.example:8443") is not None
    # With an issuer the address a request arrived at is never consulted.
    config.set_for_tests("cn1.security.authorizationserver.issuer", "https://parley.example")
    try:
        with app.test_request_context("/login", base_url="http://elsewhere.example"):
            assert security.here() == "https://parley.example"
        # With none, and no Host in hand, there is no address to accept.
        config.set_for_tests("cn1.security.authorizationserver.issuer", "")
        with app.test_request_context("/login", environ_overrides={"HTTP_HOST": ""}):
            assert security.here() is None
    finally:
        config.set_for_tests("cn1.security.authorizationserver.issuer", "http://localhost")


def test_the_session_cookie_is_not_sent_from_other_sites_or_read_by_scripts(client):
    header = _login(client).headers.get("Set-Cookie")
    assert header is not None
    assert "HttpOnly" in header, header
    assert "SameSite=Lax" in header or "SameSite=Strict" in header, header


def test_the_session_ends_when_the_app_has_its_tokens(client):
    session = api.session(client, D.ALICE, D.PASSWORD)
    location = _authorize(client, session, HERE)
    assert "code=" in location, location
    tokens = json.loads(_exchange(client, _code_from(client, session)).get_data(as_text=True))
    # Asking nicely does not end it: only a POST does.
    client.get("/logout", headers={"Cookie": "CN1SESSION=" + session})
    assert "code=" in _authorize(client, session, HERE)
    ended = _form(client, "/logout", ORIGIN, cookie=session)
    assert ended.status_code == 204
    assert ended.headers.get("Location") is None
    # The cookie earns no more codes...
    after = _authorize(client, session, HERE)
    assert after is None or "code=" not in after, str(after)
    # ...and the tokens it earned are untouched.
    assert client.get("/api/me", headers=api.bearer(tokens["access_token"])).status_code == 200
    r = client.post("/oauth2/token", data={"grant_type": "refresh_token", "refresh_token": tokens["refresh_token"],
                                           "client_id": api.CLIENT_ID})
    assert r.status_code == 200


def test_the_code_page_is_data_and_nothing_else(client):
    page = client.get(security.WEB_REDIRECT_PATH + "?code=%3Cscript%3Ealert(1)%3C/script%3E&state=s")
    assert page.status_code == 200
    assert str(page.headers.get("Content-Type")).startswith("application/json")
    assert page.headers.get("X-Content-Type-Options") == "nosniff"
    assert page.headers.get("Cache-Control") == "no-store"


def test_an_issuer_is_the_only_web_address_when_one_is_configured(app):
    config.set_for_tests("cn1.security.authorizationserver.issuer", "https://parley.example")
    try:
        with app.test_request_context("/oauth2/authorize", base_url="http://elsewhere.example"):
            uris = security._redirects()
        assert "https://parley.example/signin/code" in uris, uris
        assert security.LOOPBACK_REDIRECT in uris, uris
        assert len(uris) == 2, uris
        # With none configured and no request in hand, nothing is added.
        config.set_for_tests("cn1.security.authorizationserver.issuer", "")
        with app.test_request_context("/oauth2/authorize", environ_overrides={"HTTP_HOST": ""}):
            assert len(security._redirects()) == 1
    finally:
        config.set_for_tests("cn1.security.authorizationserver.issuer", "http://localhost")
