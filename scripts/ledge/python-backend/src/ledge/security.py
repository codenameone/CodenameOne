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
"""``SecurityConfig``: sign-in, the OAuth 2 authorization server the app
signs in against, and the bearer tokens every ``/api`` call carries.

The app's flow (``ledge.net.session`` in the Python client, ``Session`` in
the Java one) is the authorization-code grant with PKCE, made without a
browser:

1. ``POST /login`` with the form fields ``username`` and ``password``:
   200 ``{"signedIn":true}`` and a ``CN1SESSION`` cookie, or 401
   ``{"signedIn":false}``; 429 past ``ledge.signin.per-minute`` a minute.
2. ``GET /oauth2/authorize`` with that cookie, ``client_id=ledge-app``, the
   loopback redirect, ``code_challenge`` and ``code_challenge_method=S256``:
   302 to the redirect with ``code`` and ``state``. The web build uses the
   redirect ``/signin/code`` on this server, which answers the code as JSON.
3. ``POST /oauth2/token``, grant ``authorization_code`` with the verifier,
   or ``refresh_token``: ``access_token``, ``refresh_token``,
   ``token_type`` Bearer, ``expires_in`` 300 and ``scope``.
4. ``POST /oauth2/revoke`` and ``POST /logout`` (204) end it.

Where this differs from the Java server, and why:

- Access tokens are HS256 JWTs signed with ``ledge.jwt.secret`` (random per
  process when unset), not RS256: the Python runtime's ``cryptography`` has
  ciphers, not RSA signatures. ``/oauth2/jwks`` therefore publishes no keys
  -- this server is the only one that checks its tokens -- and no
  ``id_token`` is issued; the app does not need one.
- Sessions, codes and refresh tokens are rows of this server's own tables,
  not Spring Authorization Server's.
"""
import base64
import hashlib
import hmac
import json
import secrets

from flask import Blueprint, g, redirect, request
from sqlalchemy import delete

from ledge import clock, config, ids
from ledge.domain import Account, AuthCode, RefreshToken, SignIn
from ledge.web import RateLimiter, client_address, json_response, text_response

CLIENT_ID = "ledge-app"
LOOPBACK_REDIRECT = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
AUDIENCE = "urn:ledge:api"
SESSION_COOKIE = "CN1SESSION"
SCOPES = ("openid", "profile")

ACCESS_SECONDS = 300
REFRESH_MILLIS = 7 * clock.DAY
CODE_MILLIS = 5 * 60 * 1000
SESSION_MILLIS = 60 * 60 * 1000

# PBKDF2-SHA256 for passwords. Modest on purpose: the test and dev profiles
# hash a password for each of the nineteen demo accounts at start-up.
HASH_ITERATIONS = 30000

bp = Blueprint("security", __name__)

_secret = [None]
_sign_ins = [None]


def secret():
    if _secret[0] is None:
        configured = config.get("ledge.jwt.secret", "")
        _secret[0] = configured.encode("utf-8") if len(configured) >= 32 else secrets.token_bytes(32)
    return _secret[0]


# -- passwords

def encode_password(password):
    salt = secrets.token_hex(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("ascii"), HASH_ITERATIONS)
    return "pbkdf2-sha256$%d$%s$%s" % (HASH_ITERATIONS, salt, digest.hex())


def password_matches(password, encoded):
    parts = (encoded or "").split("$")
    if len(parts) != 4 or parts[0] != "pbkdf2-sha256":
        return False
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), parts[2].encode("ascii"), int(parts[1]))
    return hmac.compare_digest(digest.hex(), parts[3])


# -- tokens

def _b64(data):
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


def _unb64(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def here():
    """The address the caller reached this server by: the issuer."""
    issuer = config.get("cn1.security.authorizationserver.issuer", "")
    if issuer:
        return issuer
    host = request.headers.get("Host", "")
    if not host:
        return None
    return request.scheme + "://" + host


def access_token(username, scope):
    now = clock.wall() // 1000
    header = {"alg": "HS256", "typ": "at+jwt"}
    claims = {"iss": here(), "sub": username, "aud": AUDIENCE, "iat": now, "nbf": now,
              "exp": now + ACCESS_SECONDS, "jti": secrets.token_urlsafe(16), "client_id": CLIENT_ID,
              "scope": scope}
    signing = _b64(json.dumps(header, separators=(",", ":")).encode("utf-8")) + "." + \
        _b64(json.dumps(claims, separators=(",", ":")).encode("utf-8"))
    sig = hmac.new(secret(), signing.encode("ascii"), hashlib.sha256).digest()
    return signing + "." + _b64(sig)


def subject_of(token):
    """The username a bearer token was issued to, or None when it is not
    one of ours, has expired, or was issued for another audience or address."""
    parts = token.split(".")
    if len(parts) != 3:
        return None
    try:
        header = json.loads(_unb64(parts[0]).decode("utf-8"))
        if not isinstance(header, dict) or header.get("alg") != "HS256":
            return None
        expected = hmac.new(secret(), (parts[0] + "." + parts[1]).encode("ascii"), hashlib.sha256).digest()
        if not hmac.compare_digest(_b64(expected), parts[2]):
            return None
        claims = json.loads(_unb64(parts[1]).decode("utf-8"))
    except Exception:
        return None
    if not isinstance(claims, dict):
        return None
    now = clock.wall() // 1000
    aud = claims.get("aud")
    auds = aud if isinstance(aud, list) else [aud]
    if AUDIENCE not in auds:
        return None
    if not isinstance(claims.get("exp"), int) or claims["exp"] + 60 < now:
        return None
    if isinstance(claims.get("nbf"), int) and claims["nbf"] - 60 > now:
        return None
    if claims.get("iss") != here():
        return None
    sub = claims.get("sub")
    return sub if isinstance(sub, str) else None


def _unauthorized():
    r = text_response(401, "")
    r.headers["WWW-Authenticate"] = "Bearer"
    return r


def authenticate(s, admin):
    """Sets ``g.username`` from the bearer token, or answers the refusal:
    401 without a valid token or for a disabled account, 403 for a player
    on an admin route. The account is read on every call, so a suspension
    takes effect at once rather than when the token expires."""
    header = request.headers.get("Authorization", "")
    if not header.startswith("Bearer "):
        return _unauthorized()
    name = subject_of(header[7:].strip())
    if name is None:
        r = _unauthorized()
        r.headers["WWW-Authenticate"] = 'Bearer error="invalid_token"'
        return r
    account = s.get(Account, name)
    if account is None or not account.enabled:
        return _unauthorized()
    if admin and "ADMIN" not in account.roles.split(","):
        return text_response(403, "")
    g.username = name
    return None


# -- accounts (Spring's JdbcUserDetailsManager)

def create_user(s, username, password, admin):
    s.add(Account(username=username, password=encode_password(password), enabled=1,
                  roles="PLAYER,ADMIN" if admin else "PLAYER"))


def user_exists(s, username):
    return s.get(Account, username) is not None


def is_admin(s, username):
    a = s.get(Account, username)
    return a is not None and "ADMIN" in a.roles.split(",")


def is_enabled(s, username):
    a = s.get(Account, username)
    return a is not None and bool(a.enabled)


def set_enabled(s, username, enabled):
    a = s.get(Account, username)
    if a is not None and bool(a.enabled) != enabled:
        a.enabled = 1 if enabled else 0


# -- the sign-in endpoints

def _same_origin_refusal():
    """Refuses a cross-site POST to the sign-in endpoints."""
    origin = request.headers.get("Origin", "")
    if not origin:
        return None
    address = here()
    if address is not None:
        path = address.find("/", address.find("://") + 3)
        root = address if path < 0 else address[:path]
        if origin.lower() == root.lower():
            return None
    return json_response({"error": "cross_origin"}, 403, no_store=True)


def _session_user(s):
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        return None
    row = s.get(SignIn, ids.sha256(token))
    if row is None or row.expires_at < clock.wall():
        return None
    return row.username if is_enabled(s, row.username) else None


def _with_session(fn):
    from ledge import db

    def run():
        s = db.session()
        try:
            r = fn(s)
            s.commit()
            return r
        except Exception:
            s.rollback()
            raise
        finally:
            s.close()

    run.__name__ = fn.__name__
    return run


@bp.route("/login", methods=["POST"])
@_with_session
def login(s):
    refused = _same_origin_refusal()
    if refused is not None:
        return refused
    if _sign_ins[0] is None:
        _sign_ins[0] = RateLimiter(int(config.get("ledge.signin.per-minute", "10")), 60)
    if not _sign_ins[0].allow(client_address()):
        return json_response({"error": "too_many_requests"}, 429, no_store=True)
    username = (request.form.get("username") or "").strip()
    password = request.form.get("password") or ""
    account = s.get(Account, username)
    if account is None or not account.enabled or not password_matches(password, account.password):
        return json_response({"signedIn": False}, 401, no_store=True)
    token = secrets.token_urlsafe(32)
    s.execute(delete(SignIn).where(SignIn.expires_at < clock.wall()))
    s.add(SignIn(id=ids.sha256(token), username=username, expires_at=clock.wall() + SESSION_MILLIS))
    r = json_response({"signedIn": True}, 200, no_store=True)
    r.set_cookie(SESSION_COOKIE, token, path="/", httponly=True, samesite="Lax")
    return r


@bp.route("/logout", methods=["POST"])
@_with_session
def logout(s):
    refused = _same_origin_refusal()
    if refused is not None:
        return refused
    token = request.cookies.get(SESSION_COOKIE)
    if token:
        row = s.get(SignIn, ids.sha256(token))
        if row is not None:
            s.delete(row)
    r = text_response(204, "")
    r.set_cookie(SESSION_COOKIE, "", max_age=0, path="/", httponly=True, samesite="Lax")
    return r


def _redirects():
    out = [LOOPBACK_REDIRECT]
    address = here()
    if address is not None:
        out.append(address + WEB_REDIRECT_PATH)
    return out


def _with_query(uri, params):
    from urllib.parse import quote
    q = "&".join("%s=%s" % (k, quote(str(v), safe="")) for k, v in params if v is not None)
    return uri + ("&" if "?" in uri else "?") + q


@bp.route("/oauth2/authorize", methods=["GET"])
@_with_session
def authorize(s):
    a = request.args
    redirect_uri = a.get("redirect_uri") or LOOPBACK_REDIRECT
    if a.get("client_id") != CLIENT_ID or redirect_uri not in _redirects():
        return json_response({"error": "invalid_request"}, 400, no_store=True)
    state = a.get("state")
    username = _session_user(s)
    if username is None:
        return redirect("/login")
    if a.get("response_type") != "code":
        return redirect(_with_query(redirect_uri, [("error", "unsupported_response_type"), ("state", state)]))
    challenge = a.get("code_challenge") or ""
    if a.get("code_challenge_method") != "S256" or len(challenge) < 43:
        return redirect(_with_query(redirect_uri, [("error", "invalid_request"), ("state", state)]))
    scope = [x for x in (a.get("scope") or "").split(" ") if x]
    if any(x not in SCOPES for x in scope):
        return redirect(_with_query(redirect_uri, [("error", "invalid_scope"), ("state", state)]))
    code = secrets.token_urlsafe(32)
    s.execute(delete(AuthCode).where(AuthCode.expires_at < clock.wall()))
    s.add(AuthCode(id=ids.sha256(code), username=username, redirect_uri=redirect_uri, scope=" ".join(scope),
                   challenge=challenge, expires_at=clock.wall() + CODE_MILLIS))
    return redirect(_with_query(redirect_uri, [("code", code), ("state", state), ("iss", here())]))


def _token_error(error, code=400):
    return json_response({"error": error}, code, no_store=True)


def _tokens(s, username, scope, refresh):
    if refresh is None:
        refresh = secrets.token_urlsafe(48)
        s.add(RefreshToken(id=ids.sha256(refresh), username=username, scope=scope,
                           expires_at=clock.wall() + REFRESH_MILLIS))
    return json_response({"access_token": access_token(username, scope), "token_type": "Bearer",
                          "expires_in": ACCESS_SECONDS, "scope": scope, "refresh_token": refresh},
                         200, no_store=True)


@bp.route("/oauth2/token", methods=["POST"])
@_with_session
def token(s):
    f = request.form
    if f.get("client_id", CLIENT_ID) != CLIENT_ID:
        return _token_error("invalid_client", 401)
    grant = f.get("grant_type")
    if grant == "authorization_code":
        code = f.get("code") or ""
        row = s.get(AuthCode, ids.sha256(code)) if code else None
        if row is None:
            return _token_error("invalid_grant")
        s.delete(row)
        verifier = f.get("code_verifier") or ""
        expected = _b64(hashlib.sha256(verifier.encode("ascii", "replace")).digest())
        if row.expires_at < clock.wall() or f.get("redirect_uri") != row.redirect_uri \
                or not hmac.compare_digest(expected, row.challenge):
            return _token_error("invalid_grant")
        if not is_enabled(s, row.username):
            return _token_error("invalid_grant")
        return _tokens(s, row.username, row.scope, None)
    if grant == "refresh_token":
        presented = f.get("refresh_token") or ""
        row = s.get(RefreshToken, ids.sha256(presented)) if presented else None
        if row is None or row.expires_at < clock.wall() or not is_enabled(s, row.username):
            return _token_error("invalid_grant")
        return _tokens(s, row.username, row.scope, presented)
    return _token_error("unsupported_grant_type")


@bp.route("/oauth2/revoke", methods=["POST"])
@_with_session
def revoke(s):
    presented = request.form.get("token") or ""
    if presented:
        row = s.get(RefreshToken, ids.sha256(presented))
        if row is not None:
            s.delete(row)
    return text_response(200, "")


@bp.route("/oauth2/jwks", methods=["GET"])
def jwks():
    return json_response({"keys": []})


@bp.route(WEB_REDIRECT_PATH, methods=["GET"])
def sign_in_code():
    """``SignInCodePage``: the web build's redirect target, answering the
    code it was handed as JSON."""
    out = {}
    for k in ("code", "state", "error"):
        v = request.args.get(k)
        if v is not None:
            out[k] = v
    r = json_response(out, 200 if "code" in out else 400, no_store=True)
    r.headers["X-Content-Type-Options"] = "nosniff"
    return r

