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

The app's flow (``plaza.net.session`` in the Python client, ``Session`` in
the Java one) is the authorization-code grant with PKCE, made without a
browser:

1. ``POST /login`` with the form fields ``username`` and ``password``:
   200 ``{"signedIn":true}`` and a ``CN1SESSION`` cookie, or 401
   ``{"signedIn":false}``; 429 past ``plaza.signin.per-minute`` a minute.
2. ``GET /oauth2/authorize`` with that cookie, ``client_id=plaza-app``, the
   loopback redirect, ``code_challenge`` and ``code_challenge_method=S256``:
   302 to the redirect with ``code`` and ``state``. The web build uses the
   redirect ``/signin/code`` on this server, which answers the code as JSON.
3. ``POST /oauth2/token``, grant ``authorization_code`` with the verifier,
   or ``refresh_token``: ``access_token``, ``refresh_token``,
   ``token_type`` Bearer, ``expires_in`` 300, ``scope`` and, for the
   ``openid`` scope, an ``id_token``. A refresh token is replaced every
   time it is used and lasts an hour from its last use; presenting one that
   was replaced revokes the whole grant.
4. ``POST /oauth2/revoke`` and ``POST /logout`` (204) end it.

The tokens are what the Java server's authorization server issues, signed by
the same backend classes (``plaza.jose``): RS256 under the keys named by
``cn1.security.authorizationserver.jwk.keys`` (a key made at start-up on a
development profile), access tokens typed ``at+jwt`` with ``iss``, ``sub``,
``aud``, ``iat``, ``nbf``, ``exp``, ``jti``, ``client_id`` and ``scope``,
ID tokens with ``azp``, ``at_hash``, ``auth_time``, ``amr``, ``nonce`` and
``sid``. ``/oauth2/jwks``, ``/.well-known/openid-configuration`` and
``/userinfo`` answer as there.

Sessions, codes and refresh tokens are rows of this server's own tables.
"""
import hashlib
import hmac
import secrets

from flask import Blueprint, Response, g, redirect, request
from sqlalchemy import delete

from plaza import clock, config, ids, jose
from plaza.domain import Account, AuthCode, RefreshToken, SignIn
from plaza.web import RateLimiter, client_address, json_response, text_response

CLIENT_ID = "plaza-app"
LOOPBACK_REDIRECT = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
AUDIENCE = "urn:plaza:api"
SESSION_COOKIE = "CN1SESSION"
SCOPES = ("openid", "profile")

# TokenSettings' defaults, which the Java server's client keeps.
ACCESS_SECONDS = 300
ID_TOKEN_SECONDS = 1800
REFRESH_MILLIS = 3600 * 1000
CODE_MILLIS = 300 * 1000
SESSION_MILLIS = 30 * 60 * 1000

# PBKDF2-SHA256 for passwords. Modest on purpose: the test and dev profiles
# hash a password for each of the nineteen demo accounts at start-up.
HASH_ITERATIONS = 30000

bp = Blueprint("security", __name__)

_sign_ins = [None]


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

def here():
    """The address the caller reached this server by: the issuer."""
    issuer = config.get("cn1.security.authorizationserver.issuer", "")
    if issuer:
        return issuer
    host = request.headers.get("Host", "")
    if not host:
        return None
    return request.scheme + "://" + host


def access_token(username, scope, grant=""):
    """``OAuth2AuthorizationServer.issue``'s access token: an ``at+jwt``
    for ``AUDIENCE``, its ``jti`` led by the id of the grant it was issued
    under."""
    now = clock.wall() // 1000
    claims = {"iss": here(), "sub": username, "aud": [AUDIENCE], "iat": now, "nbf": now,
              "exp": now + ACCESS_SECONDS, "jti": (grant + "." if grant else "") + jose.random(12),
              "client_id": CLIENT_ID}
    if scope:
        claims["scope"] = scope
    return jose.sign(claims, "at+jwt")


def id_token(username, scope, access, auth_time, nonce, sid):
    """The ID token issued with an access token for the ``openid`` scope:
    for the client, naming the user and how and when they signed in."""
    now = clock.wall() // 1000
    claims = {}
    if "profile" in scope.split(" "):
        claims["preferred_username"] = username
    claims["sub"] = username
    claims["iss"] = here()
    claims["aud"] = [CLIENT_ID]
    claims["iat"] = now
    claims["exp"] = now + ID_TOKEN_SECONDS
    claims["azp"] = CLIENT_ID
    claims["at_hash"] = jose.left_half(access)
    if auth_time:
        claims["auth_time"] = auth_time
    claims["amr"] = ["pwd"]
    if nonce:
        claims["nonce"] = nonce
    if sid:
        claims["sid"] = sid
    return jose.sign(claims, "JWT")


def claims_of(token):
    """The claims of an access token of ours that is valid now, for this
    audience and issued at this address; None otherwise."""
    claims = jose.verify(token)
    if claims is None or AUDIENCE not in claims["aud"] or claims["iss"] != here() or not claims["sub"]:
        return None
    return claims


def subject_of(token):
    """The username a bearer token was issued to, or None when it is not
    one of ours, has expired, or was issued for another audience or address."""
    claims = claims_of(token)
    return None if claims is None else claims["sub"]


def _unauthorized():
    r = text_response(401, "")
    r.headers["WWW-Authenticate"] = "Bearer"
    return r


def authenticate(s, role, optional=False):
    """Sets ``g.username`` (and ``g.grant``, the grant the token was issued
    under) from the bearer token, or answers the refusal: 401 without a
    valid token or for a disabled account, 403 for an account without
    ``role`` (None for any account). The account is read on every call, so a
    suspension or a role taken away takes effect at once rather than when
    the token expires. ``role`` may be a tuple, any of whose roles will do.
    With ``optional`` a request carrying no token is let through unnamed
    (the feeds that anyone may read), while one carrying a bad token is
    still refused, as the resource server does."""
    header = request.headers.get("Authorization", "")
    if not header.startswith("Bearer "):
        if optional:
            return None
        return _unauthorized()
    claims = claims_of(header[7:].strip())
    name = None if claims is None else claims["sub"]
    if name is None:
        r = _unauthorized()
        r.headers["WWW-Authenticate"] = 'Bearer error="invalid_token"'
        return r
    account = s.get(Account, name)
    if account is None or not account.enabled:
        return _unauthorized()
    held = account.roles.split(",")
    if role is not None and not any(r in held for r in ((role,) if isinstance(role, str) else role)):
        return text_response(403, "")
    g.username = name
    g.roles = held
    jti = claims["jti"]
    g.grant = jti[:jti.index(".")] if "." in jti else ""
    return None


# -- accounts (Spring's JdbcUserDetailsManager)

def create_user(s, username, password, roles):
    s.add(Account(username=username, password=encode_password(password), enabled=1, roles=",".join(roles)))


def user_exists(s, username):
    return s.get(Account, username) is not None


def roles_of(s, username):
    """The account's roles, as a list; empty for no account."""
    a = s.get(Account, username)
    return [] if a is None or not a.roles else a.roles.split(",")


def set_roles(s, username, roles):
    a = s.get(Account, username)
    if a is not None:
        a.roles = ",".join(roles)


def is_enabled(s, username):
    a = s.get(Account, username)
    return a is not None and bool(a.enabled)


def set_enabled(s, username, enabled):
    a = s.get(Account, username)
    if a is not None and bool(a.enabled) != enabled:
        a.enabled = 1 if enabled else 0


def delete_user(s, username):
    a = s.get(Account, username)
    if a is not None:
        s.delete(a)


def password_of_matches(s, username, password):
    a = s.get(Account, username)
    return a is not None and password_matches(password, a.password)


def change_password(s, username, password):
    a = s.get(Account, username)
    if a is not None:
        a.password = encode_password(password)


# -- Grants (the app kit's): ending an account's sign-ins

def end_others(s, username):
    """``Grants.endOthers``: every grant of the account but the one this
    request's token was issued under, with its refresh tokens and codes."""
    _end(s, username, getattr(g, "grant", ""))


def end_all(s, username):
    _end(s, username, "")


def _end(s, username, kept):
    s.execute(delete(RefreshToken).where(RefreshToken.username == username).where(RefreshToken.grant != kept))
    s.execute(delete(AuthCode).where(AuthCode.username == username).where(AuthCode.grant != kept))


def ascii_lower(text):
    """Folds A-Z only: the address is ASCII, and the server's locale must
    not change it."""
    out = []
    for c in text:
        out.append(chr(ord(c) + 32) if "A" <= c <= "Z" else c)
    return "".join(out)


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


def _session(s):
    """The sign-in the request's cookie names, while it lasts and the
    account is enabled; None otherwise."""
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        return None
    row = s.get(SignIn, ids.sha256(token))
    if row is None or row.expires_at < clock.wall():
        return None
    return row if is_enabled(s, row.username) else None


def _with_session(fn):
    from plaza import db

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
        _sign_ins[0] = RateLimiter(int(config.get("plaza.signin.per-minute", "10")), 60)
    if not _sign_ins[0].allow(client_address()):
        return json_response({"error": "too_many_requests"}, 429, no_store=True)
    # Accounts are named by their address in lower case, so signing in is
    # not case sensitive about it.
    username = ascii_lower((request.form.get("username") or "").strip())
    password = request.form.get("password") or ""
    account = s.get(Account, username)
    if account is None or not account.enabled or not password_matches(password, account.password):
        return json_response({"signedIn": False}, 401, no_store=True)
    token = open_session(s, username)
    r = json_response({"signedIn": True}, 200, no_store=True)
    r.set_cookie(SESSION_COOKIE, token, path="/", httponly=True, samesite="Lax")
    return r


def open_session(s, username):
    """Signs ``username`` in: the cookie value that names the new session."""
    token = secrets.token_urlsafe(32)
    now = clock.wall()
    s.execute(delete(SignIn).where(SignIn.expires_at < now))
    timeout = int(config.get("cn1.session.timeout", "1800")) * 1000
    s.add(SignIn(id=ids.sha256(token), username=username, expires_at=now + timeout, auth_time=now // 1000,
                 sid=jose.random(16)))
    return token


def end_session(s, token):
    """Signs out the session a cookie value names."""
    if token:
        row = s.get(SignIn, ids.sha256(token))
        if row is not None:
            s.delete(row)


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
    session = _session(s)
    if session is None:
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
    s.add(AuthCode(id=ids.sha256(code), username=session.username, redirect_uri=redirect_uri,
                   scope=" ".join(scope), challenge=challenge, expires_at=clock.wall() + CODE_MILLIS,
                   grant=ids.next_id(), nonce=a.get("nonce"), auth_time=session.auth_time, sid=session.sid))
    return redirect(_with_query(redirect_uri, [("code", code), ("state", state), ("iss", here())]))


def _token_error(error, code=400):
    return json_response({"error": error}, code, no_store=True)


def _tokens(s, row):
    """The answer of the token endpoint for a grant: a new access token, a
    new refresh token in place of any it was asked with, and an ID token
    when the grant has the ``openid`` scope."""
    refresh = jose.random(32)
    s.add(RefreshToken(id=ids.sha256(refresh), username=row.username, scope=row.scope,
                       expires_at=clock.wall() + REFRESH_MILLIS, grant=row.grant, replaced=0, nonce=row.nonce,
                       auth_time=row.auth_time, sid=row.sid))
    access = access_token(row.username, row.scope, row.grant)
    answer = {"access_token": access, "token_type": "Bearer", "expires_in": ACCESS_SECONDS}
    if row.scope:
        answer["scope"] = row.scope
    answer["refresh_token"] = refresh
    if "openid" in row.scope.split(" "):
        answer["id_token"] = id_token(row.username, row.scope, access, row.auth_time, row.nonce, row.sid)
    return json_response(answer, 200, no_store=True)


def _revoke_grant(s, grant):
    if grant:
        s.execute(delete(RefreshToken).where(RefreshToken.grant == grant))


@bp.route("/oauth2/token", methods=["POST"])
@_with_session
def token(s):
    # The token endpoint changes something on the sign-in chain too, so a
    # browser page of another site may not post to it.
    refused = _same_origin_refusal()
    if refused is not None:
        return refused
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
        expected = _s256(verifier)
        if row.expires_at < clock.wall() or f.get("redirect_uri") != row.redirect_uri \
                or not hmac.compare_digest(expected, row.challenge):
            return _token_error("invalid_grant")
        if not is_enabled(s, row.username):
            return _token_error("invalid_grant")
        return _tokens(s, row)
    if grant == "refresh_token":
        presented = f.get("refresh_token") or ""
        row = s.get(RefreshToken, ids.sha256(presented)) if presented else None
        if row is None:
            return _token_error("invalid_grant")
        if row.replaced:
            # A refresh token used twice was stolen, or the one using it
            # now is the thief: the whole grant goes.
            _revoke_grant(s, row.grant)
            return _token_error("invalid_grant")
        if row.expires_at < clock.wall() or not is_enabled(s, row.username):
            return _token_error("invalid_grant")
        row.replaced = 1
        return _tokens(s, row)
    return _token_error("unsupported_grant_type")


def _s256(verifier):
    import base64
    digest = hashlib.sha256(verifier.encode("ascii", "replace")).digest()
    return base64.urlsafe_b64encode(digest).decode("ascii").rstrip("=")


@bp.route("/oauth2/revoke", methods=["POST"])
@_with_session
def revoke(s):
    """Revoking either token ends the grant it was issued under."""
    presented = request.form.get("token") or ""
    if presented:
        row = s.get(RefreshToken, ids.sha256(presented))
        if row is not None:
            _revoke_grant(s, row.grant)
        elif "." in presented:
            claims = jose.verify(presented)
            jti = claims.get("jti", "") if claims is not None else ""
            if "." in jti:
                _revoke_grant(s, jti[:jti.index(".")])
    return text_response(200, "")


@bp.route("/oauth2/jwks", methods=["GET"])
def jwks():
    return Response(jose.jwks_json(), status=200, content_type="application/json; charset=utf-8")


@bp.route("/.well-known/oauth-authorization-server", methods=["GET"])
def server_metadata():
    return metadata()


@bp.route("/.well-known/openid-configuration", methods=["GET"])
def metadata():
    """What a client library reads to find the endpoints and the keys."""
    issuer = here()
    m = {"issuer": issuer,
         "authorization_endpoint": issuer + "/oauth2/authorize",
         "token_endpoint": issuer + "/oauth2/token",
         "jwks_uri": issuer + "/oauth2/jwks",
         "userinfo_endpoint": issuer + "/userinfo",
         "revocation_endpoint": issuer + "/oauth2/revoke",
         "response_types_supported": ["code"],
         "response_modes_supported": ["query"],
         "grant_types_supported": ["authorization_code", "refresh_token"],
         "subject_types_supported": ["public"],
         "id_token_signing_alg_values_supported": jose.algorithms(),
         "token_endpoint_auth_methods_supported": ["none"],
         "code_challenge_methods_supported": ["S256"],
         "claims_supported": ["sub", "iss", "aud", "exp", "iat", "auth_time", "amr", "nonce", "at_hash",
                              "preferred_username"],
         "authorization_response_iss_parameter_supported": True}
    return json_response(m)


@bp.route("/userinfo", methods=["GET", "POST"])
def userinfo():
    header = request.headers.get("Authorization", "")
    if not header.startswith("Bearer "):
        return _unauthorized()
    claims = claims_of(header[7:].strip())
    if claims is None:
        r = _unauthorized()
        r.headers["WWW-Authenticate"] = 'Bearer error="invalid_token"'
        return r
    scopes = claims["scope"].split(" ")
    if "openid" not in scopes:
        r = json_response({"error": "insufficient_scope"}, 403)
        r.headers["WWW-Authenticate"] = 'Bearer error="insufficient_scope"'
        return r
    out = {}
    if "profile" in scopes:
        out["preferred_username"] = claims["sub"]
    out["sub"] = claims["sub"]
    return json_response(out)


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

