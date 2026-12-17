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
"""``WebSignInTest``: the web edition's sign-in -- a status for the
password, the code handed back through this server, and nothing accepted
from another site."""
from urllib.parse import urlparse

import api
from bastion import security

ROOT = "http://localhost"
HERE = ROOT + security.WEB_REDIRECT_PATH


def authorize(client, sess, redirect):
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": api.CLIENT_ID, "redirect_uri": redirect, "scope": "openid profile",
        "state": "s-web", "code_challenge": api.CHALLENGE, "code_challenge_method": "S256"},
        headers=api.with_cookie(sess))
    return r.headers.get("Location")


def login(client, origin=None, pw=api.PASSWORD):
    return client.post("/login", data={"username": api.CUSTOMER, "password": pw},
                       headers={"Origin": origin} if origin else {})


def follow(client, location):
    u = urlparse(location)
    return client.get(u.path + ("?" + u.query if u.query else ""))


def token_for(client, code):
    return client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code, "redirect_uri": HERE,
                                              "code_verifier": api.VERIFIER, "client_id": api.CLIENT_ID})


def test_the_password_is_answered_with_a_status(client):
    accepted = login(client)
    assert accepted.status_code == 200
    # Not a redirect: a browser would follow one and report the page at its end.
    assert accepted.headers.get("Location") is None
    assert api.cookie(accepted) is not None
    refused = login(client, pw="not-the-password")
    assert refused.status_code == 401
    assert refused.headers.get("Location") is None
    assert api.cookie(refused) is None


def test_the_code_comes_back_through_this_server(client):
    sess = api.session(client, api.CUSTOMER, api.PASSWORD)
    location = authorize(client, sess, HERE)
    assert location is not None
    assert location.startswith(HERE + "?"), location
    # What the browser does next, and what the app reads.
    answer = follow(client, location)
    assert answer.status_code == 200
    assert api.parse(answer)["state"] == "s-web"
    code = api.parse(answer)["code"]
    assert code is not None
    tokens = token_for(client, code)
    assert tokens.status_code == 200
    token = api.parse(tokens)["access_token"]
    assert token is not None
    assert api.get(client, "/api/me", token).status_code == 200


def test_a_code_is_never_sent_to_another_server(client):
    sess = api.session(client, api.CUSTOMER, api.PASSWORD)
    # Same path, somebody else's server: the address has to be this one.
    elsewhere = authorize(client, sess, "http://attacker.example" + security.WEB_REDIRECT_PATH)
    assert elsewhere is None or "attacker.example" not in elsewhere, elsewhere
    other_path = authorize(client, sess, ROOT + "/somewhere/else")
    assert other_path is None or "code=" not in other_path, other_path


def test_the_installed_app_still_signs_in_its_own_way(client):
    assert api.token(client, api.CUSTOMER) is not None


def test_the_code_page_says_when_there_is_no_code(client):
    r = client.get(security.WEB_REDIRECT_PATH + "?error=access_denied&state=s-web")
    assert r.status_code == 400
    assert api.parse(r)["error"] == "access_denied"


def test_a_sign_in_another_site_submitted_is_refused(client):
    forged = login(client, "http://attacker.example")
    assert forged.status_code == 403
    assert api.cookie(forged) is None
    # A page in a sandboxed frame, or opened from a file.
    assert login(client, "null").status_code == 403
    # The same name on another port or scheme is another site.
    assert login(client, "https://localhost").status_code == 403
    assert login(client, "http://localhost:9090").status_code == 403
    # The rest of what changes something on this chain is held to it too.
    assert client.post("/oauth2/token", data={"grant_type": "authorization_code"},
                       headers={"Origin": "http://attacker.example"}).status_code == 403
    assert client.post("/logout", headers={"Origin": "http://attacker.example"}).status_code == 403


def test_a_sign_in_from_this_servers_own_page_is_accepted(client):
    # A browser spells the host in lower case; the comparison does not care.
    own = login(client, "HTTP://LOCALHOST")
    assert own.status_code == 200
    assert api.cookie(own) is not None
    # And the installed app, which is not a browser and names no origin.
    assert api.session(client, api.CUSTOMER, api.PASSWORD) is not None


def test_the_origin_is_held_to_the_issuer_when_one_is_configured():
    assert security.same_origin("https://bastion.example", "https://bastion.example")
    assert security.same_origin("https://BASTION.example", "https://bastion.example/auth")
    assert not security.same_origin("https://bastion.example.attacker.example", "https://bastion.example")
    assert not security.same_origin("http://bastion.example", "https://bastion.example")
    assert not security.same_origin("https://bastion.example:8443", "https://bastion.example")
    # With an issuer the address a request arrived at is never consulted.
    assert security.here("https://bastion.example") == "https://bastion.example"
    # With none, and no request in hand, there is no address to accept.
    assert security.here("") is None


def test_the_session_cookie_is_not_sent_from_other_sites_or_read_by_scripts(client):
    header = login(client).headers.get("Set-Cookie")
    assert header is not None
    assert "HttpOnly" in header, header
    assert "SameSite=Lax" in header or "SameSite=Strict" in header, header


def test_the_session_ends_when_the_app_has_its_tokens(client):
    sess = api.session(client, api.CUSTOMER, api.PASSWORD)
    location = authorize(client, sess, HERE)
    assert "code=" in location, location
    tokens = api.parse(token_for(client, api.parse(follow(client, location))["code"]))
    # Asking nicely does not end it: only a POST does.
    client.get("/logout", headers=api.with_cookie(sess))
    assert "code=" in authorize(client, sess, HERE)
    headers = api.with_cookie(sess)
    headers["Origin"] = ROOT
    ended = client.post("/logout", headers=headers)
    assert ended.status_code == 204
    assert ended.headers.get("Location") is None
    # The cookie earns no more codes...
    after = authorize(client, sess, HERE)
    assert after is None or "code=" not in after, after
    # ...and the tokens it earned are untouched.
    assert api.get(client, "/api/me", tokens["access_token"]).status_code == 200
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "refresh_token": tokens["refresh_token"],
                                              "client_id": api.CLIENT_ID}).status_code == 200


def test_the_code_page_is_data_and_nothing_else(client):
    page = client.get(security.WEB_REDIRECT_PATH + "?code=%3Cscript%3Ealert(1)%3C/script%3E&state=s")
    assert page.status_code == 200
    assert str(page.content_type).startswith("application/json"), page.content_type
    assert page.headers.get("X-Content-Type-Options") == "nosniff"
    assert page.headers.get("Cache-Control") == "no-store"


def test_an_issuer_is_the_only_web_address_when_one_is_configured():
    uris = security._redirects("https://bastion.example")
    assert "https://bastion.example/signin/code" in uris, uris
    assert security.LOOPBACK_REDIRECT in uris, uris
    assert len(uris) == 2, uris
    # With none configured and no request in hand, nothing is added.
    assert len(security._redirects("")) == 1
