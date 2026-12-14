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
"""``SecurityConfig`` and ``SignInGuard``: sign-in, the authenticator-app
step, the OAuth 2 authorization server the app signs in against, and the
bearer tokens every ``/api`` call carries.

The app's flow (``bastion.net.session``) is the authorization-code grant
with PKCE, made without a browser:

1. ``POST /login`` with ``username`` and ``password``: 200
   ``{"signedIn":true,"authenticated":true}`` and a ``CN1SESSION`` cookie;
   for an account with an authenticator app, 302 to ``/login/mfa`` with the
   cookie of a sign-in that is still pending. 401 for a wrong password, 423
   while the account is locked (``bastion.lockout.*``), 403 for an account
   that signs in with a passkey, 429 past ``bastion.signin.per-minute``.
2. ``POST /login/mfa`` with that cookie and ``code`` (the app's code, or a
   recovery code): 200 as above; a wrong code 302 ``/login/mfa?error``, a
   sign-in that was not pending 302 ``/login?error``; 429 past the
   attempt limits, which are the backend's (5 a user, 3 a client network,
   in 300 seconds; recovery codes counted apart).
3. ``GET /oauth2/authorize``, then ``POST /oauth2/token``: an access token
   for ``urn:bastion:api`` carrying ``auth_time`` and ``amr`` ("pwd", or
   "pwd otp mfa" after the code), lasting 300 seconds, and a refresh token
   replaced on every use that lasts 12 hours.
4. ``POST /oauth2/revoke`` and ``POST /logout`` (204) end it.

The staff roles count only for a token whose ``amr`` has ``otp`` or
``hwk``: an administrator signed in with a password alone is a customer.
Every sign-in is audited, and wrong passwords are counted per account into
a lockout, as ``SignInGuard`` does.

The tokens are signed by the backend's own classes (``bastion.jose``) under
the keys ``cn1.security.authorizationserver.jwk.keys`` names.
"""
import hashlib
import hmac
import secrets

from flask import Blueprint, Response, g, has_request_context, redirect, request
from sqlalchemy import delete, select, text
from sqlalchemy.exc import IntegrityError

from bastion import clock, config, ids, jose
from bastion.audit import audit
from bastion.domain import Account, AuthCode, LoginFailure, Passkey, RefreshToken, SignIn
from bastion.mfa import RecoveryCodes, Totp
from bastion.web import RateLimiter, Status, client_address, json_response, text_response

CLIENT_ID = "bastion-app"
LOOPBACK_REDIRECT = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
AUDIENCE = "urn:bastion:api"
SESSION_COOKIE = "CN1SESSION"
SCOPES = ("openid", "profile")

ACCESS_SECONDS = 300
ID_TOKEN_SECONDS = 1800
REFRESH_MILLIS = 12 * 3600 * 1000
CODE_MILLIS = 300 * 1000
SESSION_MILLIS = 30 * 60 * 1000
PENDING_MILLIS = 300 * 1000

HASH_ITERATIONS = 30000

bp = Blueprint("security", __name__)

_limits = {}


def _limiter(name, count, seconds):
    limiter = _limits.get(name)
    if limiter is None:
        limiter = RateLimiter(count, seconds)
        _limits[name] = limiter
    return limiter


def reset_for_tests():
    _limits.clear()


# -- passwords

def encode_password(password):
    salt = secrets.token_hex(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("ascii"), HASH_ITERATIONS)
    return "pbkdf2-sha256$%d$%s$%s" % (HASH_ITERATIONS, salt, digest.hex())


def password_matches(password, encoded):
    if password is None:
        return False
    parts = (encoded or "").split("$")
    if len(parts) != 4 or parts[0] != "pbkdf2-sha256":
        return False
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), parts[2].encode("ascii"), int(parts[1]))
    return hmac.compare_digest(digest.hex(), parts[3])


# -- tokens

def here(issuer=None):
    """``SecurityConfig.here``: the configured issuer, else the address the
    caller reached this server by, else (outside a request) None."""
    if issuer is None:
        issuer = config.get("cn1.security.authorizationserver.issuer", "")
    if issuer:
        return issuer
    if not has_request_context():
        return None
    host = request.headers.get("Host", "")
    if not host:
        return None
    return request.scheme + "://" + host


def access_token(username, scope, grant="", auth_time=0, amr=""):
    """The access token: an ``at+jwt`` for ``AUDIENCE`` that also carries
    when and how its sign-in was made (the Java server's token customizer)."""
    now = clock.wall() // 1000
    claims = {"iss": here(), "sub": username, "aud": [AUDIENCE], "iat": now, "nbf": now,
              "exp": now + ACCESS_SECONDS, "jti": (grant + "." if grant else "") + jose.random(12),
              "client_id": CLIENT_ID}
    if scope:
        claims["scope"] = scope
    if auth_time:
        claims["auth_time"] = auth_time
    if amr:
        claims["amr"] = amr.split(" ")
    return jose.sign(claims, "at+jwt")


def id_token(username, scope, access, auth_time, nonce, sid, amr):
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
    if amr:
        claims["amr"] = amr.split(" ")
    if nonce:
        claims["nonce"] = nonce
    if sid:
        claims["sid"] = sid
    return jose.sign(claims, "JWT")


def claims_of(token):
    claims = jose.verify(token)
    if claims is None or AUDIENCE not in claims["aud"] or claims["iss"] != here() or not claims["sub"]:
        return None
    return claims


def _unauthorized():
    r = text_response(401, "")
    r.headers["WWW-Authenticate"] = "Bearer"
    return r


def authenticate(s, role):
    """Sets ``g.username``, ``g.roles`` (the roles this token may use),
    ``g.auth_time`` and ``g.amr`` from the bearer token, or answers the
    refusal: 401 without a valid token or for a suspended account, 403 for
    a token without ``role`` (None for any account; a tuple for any of
    several). Staff roles count only after a second factor."""
    header = request.headers.get("Authorization", "")
    if not header.startswith("Bearer "):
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
    amr = claims.get("amr")
    amr = [str(x) for x in amr] if isinstance(amr, list) else []
    second = "otp" in amr or "hwk" in amr
    held = [r for r in (account.roles.split(",") if account.roles else [])
            if second or r not in (ids.ADMIN, ids.AUDITOR)]
    if role is not None:
        wanted = role if isinstance(role, tuple) else (role,)
        if not any(r in held for r in wanted):
            return text_response(403, "")
    g.username = name
    g.roles = held
    at = claims.get("auth_time")
    g.auth_time = int(at) if isinstance(at, (int, float)) and not isinstance(at, bool) else -1
    g.amr = amr
    jti = claims["jti"]
    g.grant = jti[:jti.index(".")] if "." in jti else ""
    return None


def has_role(role):
    """``Caller.hasRole``."""
    return role in (getattr(g, "roles", None) or [])


def auth_time():
    return getattr(g, "auth_time", -1)


def auth_methods():
    return getattr(g, "amr", None) or []


# -- accounts (JdbcUserDetailsManager)

def create_user(s, username, password, roles):
    s.add(Account(username=username, password=encode_password(password), enabled=1, roles=",".join(roles)))
    s.flush()


def user_exists(s, username):
    return s.get(Account, username) is not None


def roles_of(s, username):
    a = s.get(Account, username)
    return [] if a is None or not a.roles else a.roles.split(",")


def is_enabled(s, username):
    a = s.get(Account, username)
    return a is not None and bool(a.enabled)


def password_of_matches(s, username, password):
    a = s.get(Account, username)
    return a is not None and password_matches(password, a.password)


def change_password(s, username, password):
    a = s.get(Account, username)
    if a is not None:
        a.password = encode_password(password)


def end_others(s, username):
    """``Grants.endOthers``: every grant of the account but the one this
    request's token was issued under."""
    kept = getattr(g, "grant", "")
    s.execute(delete(RefreshToken).where(RefreshToken.username == username).where(RefreshToken.grant != kept))
    s.execute(delete(AuthCode).where(AuthCode.username == username).where(AuthCode.grant != kept))


def ascii_lower(value):
    out = []
    for c in value:
        out.append(chr(ord(c) + 32) if "A" <= c <= "Z" else c)
    return "".join(out)


# -- SignInGuard: the lockout

def locked(s, username):
    row = s.get(LoginFailure, username)
    return row is not None and row.locked_until > clock.wall()


def failed(s, username):
    """Counts a wrong password; the count that reaches
    ``bastion.lockout.attempts`` within the window locks the account."""
    attempts = config.get_int("bastion.lockout.attempts")
    window = config.get_int("bastion.lockout.window-seconds") * 1000
    lock = config.get_int("bastion.lockout.seconds") * 1000
    if s.get(LoginFailure, username) is None:
        # Two wrong passwords at once both find no row; the one that loses
        # the insert counts on the winner's row, as SignInGuard does. The
        # row is made in a transaction of its own, as SignInGuard.create
        # is: on MySQL a refused duplicate insert keeps a shared lock on the
        # row, and two losers each holding one then deadlock on the UPDATEs
        # below. SQLite takes turns (db.begin_exclusive), so one writer
        # holds the file and a second session there would wait on itself.
        from bastion import db
        if db.engine().url.get_backend_name() == "sqlite":
            s.add(LoginFailure(username=username, failures=0, first_at=clock.wall(), locked_until=0))
            s.flush()
        else:
            own = db.session()
            try:
                own.add(LoginFailure(username=username, failures=0, first_at=clock.wall(), locked_until=0))
                own.commit()
            except IntegrityError:
                own.rollback()
                if s.get(LoginFailure, username) is None:
                    raise
            finally:
                own.close()
    now = clock.wall()
    s.execute(text("UPDATE login_failure SET failures = 0, first_at = :now WHERE username = :u AND first_at < :cut"),
              {"now": now, "u": username, "cut": now - window})
    s.execute(text("UPDATE login_failure SET failures = failures + 1 WHERE username = :u"), {"u": username})
    if s.execute(text("UPDATE login_failure SET locked_until = :until, failures = 0, first_at = :now "
                      "WHERE username = :u AND failures >= :a"),
                 {"until": now + lock, "now": now, "u": username, "a": attempts}).rowcount == 1:
        audit.append(s, username, "ACCOUNT_LOCKED", username, "%d wrong passwords; %ds" % (attempts, lock // 1000))
    s.expire_all()


def cleared(s, username):
    row = s.get(LoginFailure, username)
    if row is not None:
        s.delete(row)
        s.flush()


def recheck(s, username, password, event, code, english):
    """``SignInGuard.recheck``: the password again before something that
    matters, audited and counted into the lockout when it is wrong. A
    refusal commits what it audited first."""
    if locked(s, username):
        audit.append_now(s, username, event, username, "account locked")
        raise ids.refused(423, "account-locked", "Too many wrong passwords: this account is locked for a while")
    if not password:
        audit.append_now(s, username, event, username, "no password")
        raise ids.refused(403, code, english)
    if not password_of_matches(s, username, password):
        failed(s, username)
        audit.append_now(s, username, event, username, "password")
        raise ids.refused(403, code, english)
    cleared(s, username)


def has_passkey(s, username):
    return s.scalars(select(Passkey.id).where(Passkey.username == username).limit(1)).first() is not None


# -- the sign-in endpoints

def same_origin(origin, address):
    """``SecurityConfig.sameOrigin``: whether ``origin`` is the scheme, host
    and port of ``address``, ignoring case."""
    if not origin or address is None:
        return False
    path = address.find("/", address.find("://") + 3)
    root = address if path < 0 else address[:path]
    return origin.lower() == root.lower()


def _same_origin_refusal():
    origin = request.headers.get("Origin", "")
    if not origin or same_origin(origin, here()):
        return None
    return json_response({"error": "cross_origin"}, 403, no_store=True)


def _cookie_row(s):
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        return None
    row = s.get(SignIn, ids.sha256(token))
    if row is None or row.expires_at < clock.wall():
        return None
    return row


def _session(s):
    """The completed sign-in the request's cookie names, while it lasts and
    the account is enabled; None otherwise."""
    row = _cookie_row(s)
    if row is None or row.pending:
        return None
    return row if is_enabled(s, row.username) else None


def _with_session(fn):
    from bastion import db

    def run(**kw):
        taken = db.begin_exclusive()
        s = db.session()
        try:
            r = fn(s, **kw)
            s.commit()
            return r
        except Status as e:
            s.rollback()
            return text_response(e.code, e.reason)
        except Exception:
            s.rollback()
            raise
        finally:
            s.close()
            db.end_exclusive(taken)

    run.__name__ = fn.__name__
    return run


def _json(code, body):
    return json_response(body, code, no_store=True)


def _too_many(seconds):
    r = text_response(429, "Too Many Requests")
    r.headers["Retry-After"] = str(max(1, seconds))
    return r


def _signin_limit():
    limiter = _limiter("signin", config.get_int("bastion.signin.per-minute"), 60)
    if not limiter.allow(client_address()):
        return _too_many(limiter.retry_after(client_address()))
    return None


def _new_session(s, username, pending, amr):
    token = secrets.token_urlsafe(32)
    now = clock.wall()
    s.execute(delete(SignIn).where(SignIn.expires_at < now))
    s.add(SignIn(id=ids.sha256(token), username=username,
                 expires_at=now + (PENDING_MILLIS if pending else SESSION_MILLIS), auth_time=now // 1000,
                 sid=jose.random(16), amr=amr, pending=1 if pending else 0))
    return token


def _with_cookie(r, token):
    r.set_cookie(SESSION_COOKIE, token, path="/", httponly=True, samesite="Lax")
    return r


# The names the passkey ceremonies (bastion.webauthn) share with this chain.
def with_session(fn):
    return _with_session(fn)


def same_origin_refusal():
    return _same_origin_refusal()


def new_cookie_token():
    """A session cookie for a ceremony started by nobody signed in yet."""
    return secrets.token_urlsafe(32)


def with_cookie(r, token):
    return _with_cookie(r, token)


def new_session(s, username, pending, amr):
    return _new_session(s, username, pending, amr)


def session_of(s):
    return _session(s)


def signin_limit(name):
    """``SecurityConfig``'s per-route sign-in limit, one limiter per rule."""
    limiter = _limiter(name, config.get_int("bastion.signin.per-minute"), 60)
    if not limiter.allow(client_address()):
        return _too_many(limiter.retry_after(client_address()))
    return None


def signed_in(s, username, how, token):
    """``SignInGuard.signedIn``: the count of wrong passwords cleared, the
    sign-in audited, and the answer."""
    cleared(s, username)
    audit.append(s, username, "SIGNIN", username, how)
    return _with_cookie(_json(200, {"signedIn": True, "authenticated": True}), token)


def refused(s, how, username, failure):
    """``SignInGuard.refused``."""
    known = len(username) > 0 and user_exists(s, username)
    if known:
        failed(s, username)
    audit.append(s, username if known else "unknown", "SIGNIN_FAILED", username if username else "-",
                 how + ": " + failure)
    return _json(401, {"signedIn": False, "authenticated": False})


@bp.route("/login", methods=["POST"])
@_with_session
def login(s):
    refusal = _same_origin_refusal()
    if refusal is not None:
        return refusal
    limited = _signin_limit()
    if limited is not None:
        return limited
    username = ascii_lower((request.form.get("username") or "").strip())
    if username and locked(s, username):
        audit.append(s, username, "SIGNIN_LOCKED", username, "password")
        return _json(423, {"signedIn": False, "locked": True})
    if username and has_passkey(s, username) and not Totp.enabled(s, username):
        audit.append(s, username, "SIGNIN_REFUSED", username, "password: the account has a passkey")
        return _json(403, {"signedIn": False, "stronger": "passkey"})
    password = request.form.get("password") or ""
    account = s.get(Account, username) if username else None
    if account is None:
        return refused(s, "password", username, "BadCredentialsException")
    if not account.enabled:
        return refused(s, "password", username, "DisabledException")
    if not password_matches(password, account.password):
        return refused(s, "password", username, "BadCredentialsException")
    if Totp.enabled(s, username):
        token = _new_session(s, username, True, "")
        r = Response("", status=302)
        r.headers["Location"] = "/login/mfa"
        r.headers["Cache-Control"] = "no-store"
        return _with_cookie(r, token)
    return signed_in(s, username, "password", _new_session(s, username, False, "pwd"))


@bp.route("/login/mfa", methods=["GET"])
def mfa_page():
    error = request.args.get("error") is not None
    html = ("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
            "<title>Enter your code</title>\n</head>\n<body>\n"
            "<form method=\"post\" action=\"/login/mfa\">\n"
            + ("<p>That code was not right. Try again.</p>\n" if error else "")
            + "<label>The code from your authenticator app <input name=\"code\" autocomplete=\"one-time-code\""
              " autofocus></label>\n<button type=\"submit\">Continue</button>\n</form>\n</body>\n</html>\n")
    return Response(html, status=200, content_type="text/html; charset=utf-8")


def _redirect(where):
    r = Response("", status=302)
    r.headers["Location"] = where
    return r


@bp.route("/login/mfa", methods=["POST"])
@_with_session
def mfa(s):
    refusal = _same_origin_refusal()
    if refusal is not None:
        return refusal
    limited = _signin_limit()
    if limited is not None:
        return limited
    row = _cookie_row(s)
    code = request.form.get("code")
    if row is not None and row.pending and has_passkey(s, row.username) and not RecoveryCodes.is_code_shaped(code):
        username = ascii_lower(row.username)
        audit.append(s, username, "SIGNIN_REFUSED", username, "totp: the account has a passkey")
        return _json(403, {"signedIn": False, "stronger": "passkey", "recovery": True})
    if row is None or not row.pending:
        if row is not None:
            s.delete(row)
        # The audited filter of the Java server: a 302 from this step is a
        # failed sign-in, recorded under the caller, who is nobody yet.
        audit.append(s, "unknown", "SIGNIN_FAILED", "unknown", "totp")
        return _redirect("/login?error")
    user = row.username
    who = ascii_lower(user)
    frm = client_address() or "net:none"
    per_user = config.get_int("cn1.security.mfa.attempts") if config.get("cn1.security.mfa.attempts") else 5
    window = (config.get_int("cn1.security.mfa.attemptsWindowSeconds")
              if config.get("cn1.security.mfa.attemptsWindowSeconds") else 300)
    per_address = (config.get_int("cn1.security.mfa.attemptsPerAddress")
                   if config.get("cn1.security.mfa.attemptsPerAddress") else per_user - per_user // 2)
    users = _limiter("mfa", per_user, window)
    addresses = _limiter("mfa-address", per_address, window)
    recovery = RecoveryCodes.is_code_shaped(code)
    here_key = ("mfa-recovery:" if recovery else "mfa:") + who + "|" + frm
    if not addresses.allow(here_key):
        return _too_many(addresses.retry_after(here_key))
    counted = "mfa:" + who
    if not recovery and not users.allow(counted):
        return _too_many(users.retry_after(counted))
    accepted = code is not None and (Totp.verify(s, user, code) or RecoveryCodes.consume(s, user, code))
    if not accepted:
        audit.append(s, "unknown", "SIGNIN_FAILED", "unknown", "totp")
        return _redirect("/login/mfa?error")
    users.reset(counted)
    addresses.reset("mfa:" + who + "|" + frm)
    addresses.reset("mfa-recovery:" + who + "|" + frm)
    s.delete(row)
    return signed_in(s, user, "password+totp", _new_session(s, user, False, "pwd otp mfa"))


@bp.route("/logout", methods=["POST"])
@_with_session
def logout(s):
    refusal = _same_origin_refusal()
    if refusal is not None:
        return refusal
    token = request.cookies.get(SESSION_COOKIE)
    if token:
        row = s.get(SignIn, ids.sha256(token))
        if row is not None:
            s.delete(row)
    r = text_response(204, "")
    r.set_cookie(SESSION_COOKIE, "", max_age=0, path="/", httponly=True, samesite="Lax")
    return r


def _redirects(issuer=None):
    """``SecurityConfig.withWebRedirect``: the loopback address, and the web
    sign-in page on this server when its address is known."""
    out = [LOOPBACK_REDIRECT]
    address = here(issuer)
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
                   grant=ids.next_id(), nonce=a.get("nonce"), auth_time=session.auth_time, sid=session.sid,
                   amr=session.amr))
    return redirect(_with_query(redirect_uri, [("code", code), ("state", state), ("iss", here())]))


def _token_error(error, code=400):
    return json_response({"error": error}, code, no_store=True)


def _tokens(s, row):
    refresh = jose.random(32)
    s.add(RefreshToken(id=ids.sha256(refresh), username=row.username, scope=row.scope,
                       expires_at=clock.wall() + REFRESH_MILLIS, grant=row.grant, replaced=0, nonce=row.nonce,
                       auth_time=row.auth_time, sid=row.sid, amr=row.amr))
    access = access_token(row.username, row.scope, row.grant, row.auth_time, row.amr)
    answer = {"access_token": access, "token_type": "Bearer", "expires_in": ACCESS_SECONDS}
    if row.scope:
        answer["scope"] = row.scope
    answer["refresh_token"] = refresh
    if "openid" in row.scope.split(" "):
        answer["id_token"] = id_token(row.username, row.scope, access, row.auth_time, row.nonce, row.sid, row.amr)
    return json_response(answer, 200, no_store=True)


def _revoke_grant(s, grant):
    if grant:
        s.execute(delete(RefreshToken).where(RefreshToken.grant == grant))


@bp.route("/oauth2/token", methods=["POST"])
@_with_session
def token(s):
    refusal = _same_origin_refusal()
    if refusal is not None:
        return refusal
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
        expected = _s256(f.get("code_verifier") or "")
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
    return Response(jose.jwks_json(), status=200, mimetype="application/json")


@bp.route("/.well-known/oauth-authorization-server", methods=["GET"])
def server_metadata():
    return metadata()


@bp.route("/.well-known/openid-configuration", methods=["GET"])
def metadata():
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
    scopes = claims.get("scope", "").split(" ")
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
    out = {}
    for k in ("code", "state", "error"):
        v = request.args.get(k)
        if v is not None:
            out[k] = v
    r = json_response(out, 200 if "code" in out else 400, no_store=True)
    # The values come from the address, which anyone can write a link to:
    # nothing should read them as anything but data.
    r.headers["X-Content-Type-Options"] = "nosniff"
    return r


def hardened(response):
    """The headers ``SecurityConfig.hardened`` sets on the sign-in chain and
    the API, plus the API's content security policy."""
    p = request.path
    if p.startswith("/api") or p.startswith("/oauth2") or p.startswith("/login") or p.startswith("/.well-known") \
            or p in ("/userinfo", "/logout") or p.startswith("/webauthn"):
        h = response.headers
        h["X-Content-Type-Options"] = "nosniff"
        h["X-Frame-Options"] = "DENY"
        if "Cache-Control" not in h:
            h["Cache-Control"] = "no-cache, no-store, max-age=0, must-revalidate"
            h["Pragma"] = "no-cache"
            h["Expires"] = "0"
        if request.is_secure:
            h["Strict-Transport-Security"] = "max-age=%d ; includeSubDomains" % (2 * 365 * 24 * 3600)
        if p.startswith("/api"):
            h["Content-Security-Policy"] = "default-src 'none'; frame-ancestors 'none'"
    return response
