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
"""``AccountTest``, ported, plus the sign-in flow the app makes."""
import base64
import hashlib
import json
from urllib.parse import parse_qs, urlparse

import api
from ledge import db, security
from ledge.account import accounts


def test_a_new_player_starts_with_the_free_scarf_and_can_rename_themselves(client):
    who = api.player("newcomer")
    me = api.ok(api.get(client, "/api/me", who))
    assert me["displayName"] == "newcomer"
    assert me["coins"] == accounts.START_COINS
    assert me["scarf"] == "scarf-ember"
    assert me["progress"] == "0000000000000"
    assert me["admin"] is False
    assert list(me) == ["username", "displayName", "coins", "progress", "bestDaily", "runs", "admin",
                        "suspended", "flagged", "scarf", "owned"]
    renamed = api.ok(api.post(client, "/api/me/profile", who, {"displayName": "Fresh Sheet"}))
    assert renamed["displayName"] == "Fresh Sheet"
    # A scarf nobody bought cannot be equipped through the profile either.
    assert api.post(client, "/api/me/profile", who, {"scarf": "scarf-gold"}).status_code == 403


def test_an_address_registers_once_and_bad_input_is_refused(client):
    body = {"email": "Twice@Test.example", "password": "long-enough", "displayName": "Twice"}
    first = api.ok(api.post(client, "/api/account/register", None, body))
    assert first["username"] == "twice@test.example"
    assert api.post(client, "/api/account/register", None, body).status_code == 409
    bad = api.post(client, "/api/account/register", None,
                   {"email": "nope", "password": "long-enough", "displayName": "Nope"})
    assert bad.status_code == 400
    assert bad.get_data(as_text=True) == "That is not an e-mail address"
    assert bad.headers["Content-Type"].startswith("text/plain")
    assert api.post(client, "/api/account/register", None,
                    {"email": "short@test.example", "password": "x", "displayName": "Short"}).status_code == 400


def test_the_demo_field_is_seeded(client):
    s = db.session()
    try:
        assert accounts.exists(s, "player@ledge.example")
        assert security.is_admin(s, "admin@ledge.example")
    finally:
        s.close()
    trouble = api.ok(api.get(client, "/api/me", "trouble@ledge.example"))
    assert trouble["flagged"] is True
    board = api.ok(api.get(client, "/api/leaderboard", "player@ledge.example", level="1-1", period="ALL"))
    assert len(board) > 0
    ghost = api.ok(api.get(client, "/api/ghost", "player@ledge.example", level="1-1"))
    assert len(ghost["log"]) > 0
    player = api.ok(api.get(client, "/api/me", "player@ledge.example"))
    assert player["progress"][0] > "0"


def test_the_api_wants_a_valid_token(client):
    r = client.get("/api/me")
    assert r.status_code == 401
    assert r.headers["WWW-Authenticate"].startswith("Bearer")
    assert client.get("/api/me", headers={"Authorization": "Bearer not.a.token"}).status_code == 401
    assert api.get(client, "/api/admin/stats", "player@ledge.example").status_code == 403


def test_the_app_signs_in_with_a_password_and_pkce(client):
    """The flow ``ledge.net.session`` makes: password, code, tokens, refresh."""
    assert client.post("/login", data={"username": "player@ledge.example", "password": "wrong"}).status_code == 401
    r = client.post("/login", data={"username": "player@ledge.example", "password": "ledge-demo"})
    assert r.status_code == 200
    assert json.loads(r.get_data(as_text=True)) == {"signedIn": True}
    cookie = r.headers["Set-Cookie"]
    assert cookie.startswith("CN1SESSION=") and "HttpOnly" in cookie
    verifier = "abcdefghijklmnopqrstuvwxyz0123456789abcdefghijk"
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": "ledge-app", "redirect_uri": "http://127.0.0.1/callback",
        "scope": "openid profile", "state": "st1", "code_challenge": challenge, "code_challenge_method": "S256",
        "nonce": "n-0S6_WzA2Mj"},
        headers={"Cookie": cookie.split(";")[0]})
    assert r.status_code == 302
    where = urlparse(r.headers["Location"])
    assert where.netloc == "127.0.0.1" and where.path == "/callback"
    query = parse_qs(where.query)
    assert query["state"] == ["st1"]
    form = {"grant_type": "authorization_code", "code": query["code"][0],
            "redirect_uri": "http://127.0.0.1/callback", "code_verifier": verifier, "client_id": "ledge-app"}
    tokens = json.loads(client.post("/oauth2/token", data=form).get_data(as_text=True))
    assert tokens["token_type"] == "Bearer" and tokens["expires_in"] == 300
    # A code is good once.
    assert client.post("/oauth2/token", data=form).status_code == 400
    me = client.get("/api/me", headers={"Authorization": "Bearer " + tokens["access_token"]})
    assert json.loads(me.get_data(as_text=True))["username"] == "player@ledge.example"
    _signed_as_the_java_server_signs(client, tokens)
    info = client.get("/userinfo", headers={"Authorization": "Bearer " + tokens["access_token"]})
    assert json.loads(info.get_data(as_text=True)) == {"preferred_username": "player@ledge.example",
                                                       "sub": "player@ledge.example"}
    refreshed = client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": "ledge-app",
                                                   "refresh_token": tokens["refresh_token"]})
    assert refreshed.status_code == 200
    second = json.loads(refreshed.get_data(as_text=True))
    # A refresh token is replaced each time it is used, and the ID token
    # still says how and when the user signed in.
    assert second["refresh_token"] != tokens["refresh_token"]
    assert _claims(second["id_token"])["nonce"] == "n-0S6_WzA2Mj"
    # Using the replaced one again ends the grant: the new one stops too.
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": "ledge-app",
                                              "refresh_token": tokens["refresh_token"]}).status_code == 400
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": "ledge-app",
                                              "refresh_token": second["refresh_token"]}).status_code == 400
    assert client.post("/logout").status_code == 204


def _part(token, index):
    text = token.split(".")[index]
    return json.loads(base64.urlsafe_b64decode(text + "=" * (-len(text) % 4)))


def _claims(token):
    return _part(token, 1)


def _signed_as_the_java_server_signs(client, tokens):
    """RS256 under a key the JWKS publishes, the Java server's claims, and a
    signature the backend's own decoder accepts from the published keys."""
    jwks = json.loads(client.get("/oauth2/jwks").get_data(as_text=True))
    assert [k["kty"] for k in jwks["keys"]] == ["RSA"]
    assert "d" not in jwks["keys"][0], "only the public half is published"
    kid = jwks["keys"][0]["kid"]
    access = tokens["access_token"]
    assert _part(access, 0) == {"alg": "RS256", "kid": kid, "typ": "at+jwt"}
    c = _claims(access)
    assert sorted(c) == ["aud", "client_id", "exp", "iat", "iss", "jti", "nbf", "scope", "sub"]
    assert c["aud"] in (["urn:ledge:api"], "urn:ledge:api") and c["client_id"] == "ledge-app"
    assert c["iss"] == "http://localhost" and c["scope"] == "openid profile" and c["exp"] - c["iat"] == 300
    id_token = tokens["id_token"]
    assert _part(id_token, 0) == {"alg": "RS256", "kid": kid, "typ": "JWT"}
    i = _claims(id_token)
    assert i["aud"] in (["ledge-app"], "ledge-app") and i["azp"] == "ledge-app"
    assert i["sub"] == "player@ledge.example" and i["preferred_username"] == "player@ledge.example"
    assert i["nonce"] == "n-0S6_WzA2Mj" and i["amr"] == ["pwd"] and i["sid"] and i["auth_time"] <= i["iat"]
    digest = hashlib.sha256(access.encode()).digest()
    assert i["at_hash"] == base64.urlsafe_b64encode(digest[:16]).decode().rstrip("=")
    assert i["exp"] - i["iat"] == 1800
    from java.com.codename1.backend.security.crypto import JwkSet
    from java.com.codename1.backend.security.oauth2.jwt import DefaultJwtDecoder
    decoder = DefaultJwtDecoder.withJwkSource(JwkSet.parse(json.dumps(jwks))).build()
    assert str(decoder.decode(access).getSubject()) == "player@ledge.example"
    meta = json.loads(client.get("/.well-known/openid-configuration").get_data(as_text=True))
    assert meta["jwks_uri"] == "http://localhost/oauth2/jwks"
    assert meta["id_token_signing_alg_values_supported"] == ["RS256"]
