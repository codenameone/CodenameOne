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
"""``WebSignInTest``: signing in from the app running in a browser, which
sees only how each request ended: no redirect it can stop at, and no cookie
it can read.

The suite fixes the issuer so tokens can be minted outside a request; the
Java tests run with none, so the address a request arrived at is the one
that counts. These tests do the same, and the ones that are about a
configured issuer set one."""
from urllib.parse import quote, urlparse

import pytest

import api
from plaza import config, security
from plaza.account import demo_accounts

VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
ISSUER_KEY = "cn1.security.authorizationserver.issuer"
HERE = "http://" + api.HOST + security.WEB_REDIRECT_PATH


@pytest.fixture(autouse=True)
def arrival_address():
    """No issuer: the address a request arrived at is this server."""
    config.set_for_tests(ISSUER_KEY, None)
    yield
    config.set_for_tests(ISSUER_KEY, "http://localhost")


def form(client, path, pairs, extra=None, session=None):
    headers = {"Host": api.HOST}
    if extra:
        headers.update(extra)
    if session is not None:
        headers["Cookie"] = "CN1SESSION=" + session
    return client.post(path, data=pairs, headers=headers)


def sign_in(client, extra=None):
    return form(client, "/login", {"username": demo_accounts.MEMBER, "password": demo_accounts.PASSWORD}, extra)


def cookie_of(response):
    for value in response.headers.getlist("Set-Cookie"):
        if value.startswith("CN1SESSION="):
            return value
    return None


def authorize(client, session, redirect):
    r = client.get("/oauth2/authorize?response_type=code&client_id=" + security.CLIENT_ID
                   + "&redirect_uri=" + quote(redirect, safe="") + "&scope=openid%20profile&state=s-web"
                   + "&code_challenge=" + CHALLENGE + "&code_challenge_method=S256",
                   headers={"Host": api.HOST, "Cookie": "CN1SESSION=" + session})
    return r.headers.get("Location")


def code_from(client, location):
    parsed = urlparse(location)
    r = client.get(parsed.path + "?" + parsed.query, headers={"Host": api.HOST})
    return r, api.parse(r)


def exchange(client, code):
    return form(client, "/oauth2/token", {"grant_type": "authorization_code", "code": code, "redirect_uri": HERE,
                                          "code_verifier": VERIFIER, "client_id": security.CLIENT_ID})


def session_of(client):
    return api.session(client, demo_accounts.MEMBER, demo_accounts.PASSWORD)


def test_the_password_is_answered_with_a_status(client):
    accepted = sign_in(client)
    assert accepted.status_code == 200
    # Not a redirect: a browser would follow one and report the page at its end.
    assert accepted.headers.get("Location") is None
    assert cookie_of(accepted) is not None
    refused = form(client, "/login", {"username": demo_accounts.MEMBER, "password": "not-the-password"})
    assert refused.status_code == 401
    assert refused.headers.get("Location") is None
    assert cookie_of(refused) is None


def test_the_code_comes_back_through_this_server(client):
    location = authorize(client, session_of(client), HERE)
    assert location is not None
    assert location.startswith(HERE + "?"), location
    # What the browser does next, and what the app reads.
    r, answer = code_from(client, location)
    assert r.status_code == 200
    assert answer["state"] == "s-web"
    code = answer["code"]
    assert code
    token = api.parse(exchange(client, code))["access_token"]
    assert token
    me = client.get("/api/me", headers={"Host": api.HOST, "Authorization": "Bearer " + token})
    assert me.status_code == 200


def test_a_code_is_never_sent_to_another_server(client):
    session = session_of(client)
    # Same path, somebody else's server: the address has to be this one.
    elsewhere = authorize(client, session, "http://attacker.example" + security.WEB_REDIRECT_PATH)
    assert elsewhere is None or "attacker.example" not in elsewhere, str(elsewhere)
    other_path = authorize(client, session, "http://" + api.HOST + "/somewhere/else")
    assert other_path is None or "code=" not in other_path, str(other_path)


def test_the_installed_app_still_signs_in_its_own_way(client):
    assert api.token(client, demo_accounts.MEMBER, demo_accounts.PASSWORD) is not None


def test_the_code_page_says_when_there_is_no_code(client):
    r = client.get(security.WEB_REDIRECT_PATH + "?error=access_denied&state=s-web", headers={"Host": api.HOST})
    assert r.status_code == 400
    assert api.parse(r)["error"] == "access_denied"


def test_a_sign_in_another_site_submitted_is_refused(client):
    forged = sign_in(client, {"Origin": "http://attacker.example"})
    assert forged.status_code == 403
    assert cookie_of(forged) is None
    # A page in a sandboxed frame, or opened from a file.
    assert sign_in(client, {"Origin": "null"}).status_code == 403
    # The same name on another port or scheme is another site.
    assert sign_in(client, {"Origin": "https://" + api.HOST}).status_code == 403
    assert sign_in(client, {"Origin": "http://plaza.test:9090"}).status_code == 403
    # The rest of what changes something on this chain is held to it too.
    assert form(client, "/oauth2/token", {"grant_type": "authorization_code"},
                {"Origin": "http://attacker.example"}).status_code == 403
    assert form(client, "/logout", {}, {"Origin": "http://attacker.example"}).status_code == 403


def test_a_sign_in_from_this_servers_own_page_is_accepted(client):
    # A browser spells the host in lower case; the comparison does not care.
    own = sign_in(client, {"Origin": "HTTP://PLAZA.TEST:8080"})
    assert own.status_code == 200
    assert cookie_of(own) is not None
    # And the installed app, which is not a browser and names no origin.
    assert session_of(client) is not None


def test_the_origin_is_held_to_the_issuer_when_one_is_configured(client):
    config.set_for_tests(ISSUER_KEY, "https://plaza.example")

    def sign_in_from(origin):
        return sign_in(client, {"Origin": origin}).status_code

    assert sign_in_from("https://plaza.example") == 200
    assert sign_in_from("https://PLAZA.example") == 200
    assert sign_in_from("https://plaza.example.attacker.example") == 403
    assert sign_in_from("http://plaza.example") == 403
    assert sign_in_from("https://plaza.example:8443") == 403
    # With an issuer the address a request arrived at is never consulted.
    with client.application.test_request_context("/", headers={"Host": "elsewhere.example"}):
        assert security.here() == "https://plaza.example"
    # With none, and no request in hand, there is no address to accept.
    config.set_for_tests(ISSUER_KEY, None)
    with client.application.test_request_context("/", environ_overrides={"HTTP_HOST": ""}):
        assert security.here() is None


def test_the_session_cookie_is_not_sent_from_other_sites_or_read_by_scripts(client):
    header = cookie_of(sign_in(client))
    assert header is not None
    assert "HttpOnly" in header, header
    assert "SameSite=Lax" in header or "SameSite=Strict" in header, header


def test_the_session_ends_when_the_app_has_its_tokens(client):
    session = session_of(client)
    location = authorize(client, session, HERE)
    assert "code=" in location, location
    r, answer = code_from(client, location)
    tokens = api.parse(exchange(client, answer["code"]))
    # Asking nicely does not end it: only a POST does.
    client.get("/logout", headers={"Host": api.HOST, "Cookie": "CN1SESSION=" + session})
    assert "code=" in authorize(client, session, HERE)
    ended = form(client, "/logout", {}, {"Origin": "http://" + api.HOST}, session)
    assert ended.status_code == 204
    assert ended.headers.get("Location") is None
    # The cookie earns no more codes...
    after = authorize(client, session, HERE)
    assert after is None or "code=" not in after, str(after)
    # ...and the tokens it earned are untouched.
    me = client.get("/api/me", headers={"Host": api.HOST, "Authorization": "Bearer " + tokens["access_token"]})
    assert me.status_code == 200
    refreshed = form(client, "/oauth2/token", {"grant_type": "refresh_token",
                                               "refresh_token": tokens["refresh_token"],
                                               "client_id": security.CLIENT_ID})
    assert refreshed.status_code == 200


def test_the_code_page_is_data_and_nothing_else(client):
    page = client.get(security.WEB_REDIRECT_PATH + "?code=%3Cscript%3Ealert(1)%3C/script%3E&state=s",
                      headers={"Host": api.HOST})
    assert page.status_code == 200
    assert str(page.content_type).startswith("application/json"), page.content_type
    assert page.headers["X-Content-Type-Options"] == "nosniff"
    assert page.headers["Cache-Control"] == "no-store"


def test_an_issuer_is_the_only_web_address_when_one_is_configured(client):
    config.set_for_tests(ISSUER_KEY, "https://plaza.example")
    with client.application.test_request_context("/", headers={"Host": "elsewhere.example"}):
        uris = security._redirects()
    assert "https://plaza.example/signin/code" in uris, uris
    assert security.LOOPBACK_REDIRECT in uris, uris
    assert len(uris) == 2, uris
    # With none configured and no request in hand, nothing is added.
    config.set_for_tests(ISSUER_KEY, None)
    with client.application.test_request_context("/", environ_overrides={"HTTP_HOST": ""}):
        assert len(security._redirects()) == 1
