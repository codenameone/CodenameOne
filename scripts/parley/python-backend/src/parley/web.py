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
"""What every endpoint shares: the error that becomes a status, the JSON
body in and out, the caller, rate limits and the transaction.

Flask rather than FastAPI: the Java server's handlers are synchronous and
answer a bad request body with 400 and its reason as plain text; FastAPI
validates bodies itself and answers 422 with its own JSON, which the app
would show as an unknown error.

``@endpoint`` does for a view what Spring did around a Java one:

- ``auth``: ``None`` (open), ``"user"`` (a valid bearer token of an enabled
  account, else 401) or ``"admin"`` (also the ADMIN role, else 403:
  ``/api/admin/**``).
- ``limit``: ``(group, requests, seconds, key)``: ``group`` names the path
  pattern whose routes share the limiter, ``requests`` is a number or the
  setting holding it, ``key`` "ip" or "principal" (the principal, else the
  address); 429 with Retry-After past it (``HttpSecurity.rateLimit``).
- one SQLAlchemy session per request, committed when the view returns and
  rolled back when it raises: ``@Transactional``.
- ``Status(code, reason)`` raised anywhere becomes that status with the
  reason as a ``text/plain`` body, as ``ResponseStatusException`` did.
- the view returns plain data, written as JSON with its keys in the order
  the view built them (the order of the Java records' fields).
"""
import json

import sys
import threading

from flask import Response, g, request

from parley import clock, db

TEXT = "text/plain; charset=utf-8"


class Status(Exception):
    """``ResponseStatusException``: answer ``code`` with ``reason``."""

    def __init__(self, code, reason=""):
        Exception.__init__(self, reason)
        self.code = code
        self.reason = reason


def text_response(code, body=""):
    return Response(body, status=code, content_type=TEXT)


def json_response(value, code=200, no_store=False):
    r = Response(json.dumps(value, separators=(",", ":")), status=code, content_type="application/json; charset=utf-8")
    if no_store:
        r.headers["Cache-Control"] = "no-store"
    return r


def body():
    """The JSON request body as a dict; {} when there is none, 400 when it
    is not a JSON object."""
    raw = request.get_data()
    if raw is None or len(raw) == 0:
        return None
    try:
        value = json.loads(raw.decode("utf-8"))
    except Exception:
        raise Status(400, "That request body is not JSON")
    if value is None:
        return None
    if not isinstance(value, dict):
        raise Status(400, "That request body is not a JSON object")
    return value


def string(b, name):
    """A string field of a body, None when absent; 400 when not a string."""
    if b is None:
        return None
    v = b.get(name)
    if v is None or isinstance(v, str):
        return v
    raise Status(400, "%s is not text" % name)


def number(b, name):
    """A whole-number field of a body, 0 when absent (a Java primitive)."""
    if b is None:
        return 0
    v = b.get(name)
    if v is None:
        return 0
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        raise Status(400, "%s is not a number" % name)
    if isinstance(v, float) and v != int(v):
        raise Status(400, "%s is not a whole number" % name)
    out = int(v)
    if out > 9223372036854775807 or out < -9223372036854775808:
        raise Status(400, "%s is too large" % name)
    return out


def boolean(b, name):
    """A boolean field of a body, False when absent (a Java primitive)."""
    if b is None:
        return False
    v = b.get(name)
    if v is None:
        return False
    if not isinstance(v, bool):
        raise Status(400, "%s is not true or false" % name)
    return v


def strings(b, name):
    """A list-of-text field of a body, None when absent."""
    if b is None:
        return None
    v = b.get(name)
    if v is None:
        return None
    if not isinstance(v, list):
        raise Status(400, "%s is not a list" % name)
    for item in v:
        if item is not None and not isinstance(item, str):
            raise Status(400, "%s is not a list of text" % name)
    return v


def query_number(name, whole=True):
    """A ``long``/``int`` (with ``whole=False`` a ``double``) query parameter:
    0 when absent, 400 when it is not a number."""
    v = request.args.get(name)
    if v is None or v == "":
        return 0 if whole else 0.0
    try:
        out = int(v) if whole else float(v)
    except ValueError:
        raise Status(400, "%s is not a number" % name)
    if not whole and (out != out or out in (float("inf"), float("-inf"))):
        raise Status(400, "%s is not a number" % name)
    return out


def caller():
    """``Caller.name()``: the signed-in username."""
    return g.username


def client_address():
    return request.headers.get("X-Forwarded-For", "").split(",")[0].strip() or request.remote_addr or ""


class RateLimiter:
    """``InMemoryRateLimiter``: a token bucket of ``count`` permits per key
    that refills over ``seconds``."""

    def __init__(self, count, seconds):
        self.count = count
        self.millis = seconds * 1000
        self.buckets = {}

    def _tokens(self, bucket, now):
        return min(float(self.count), bucket[0] + (now - bucket[1]) * self.count / float(self.millis))

    def allow(self, key):
        now = clock.wall()
        bucket = self.buckets.get(key)
        if bucket is None:
            if len(self.buckets) > 10000:
                self.buckets = {k: v for k, v in self.buckets.items() if self._tokens(v, now) < self.count}
            bucket = [float(self.count), now]
        else:
            bucket = [self._tokens(bucket, now), now]
        allowed = bucket[0] >= 1.0
        if allowed:
            bucket[0] -= 1.0
        self.buckets[key] = bucket
        return allowed

    def reset(self, key):
        self.buckets.pop(key, None)

    def retry_after(self, key):
        bucket = self.buckets.get(key)
        if bucket is None:
            return 1
        tokens = self._tokens(bucket, clock.wall())
        if tokens >= 1.0:
            return 1
        millis = (1.0 - tokens) * self.millis / self.count
        whole = int(millis)
        if millis - whole > 0.000001:
            whole += 1
        return max(1, (whole + 999) // 1000)


_limiters = {}


def reset_for_tests():
    """Forgets every rate limiter's count."""
    _limiters.clear()


def limited(group, count, seconds, key):
    """Takes a permit from the limiter ``group`` (``count`` a number or a
    setting's name) for the principal or the client address: a 429
    response when there is none left, else None."""
    from parley import config
    n = count if isinstance(count, int) else config.get_int(count)
    limiter = _limiters.get(group)
    if limiter is None:
        limiter = RateLimiter(n, seconds)
        _limiters[group] = limiter
    who = g.username if key == "principal" and getattr(g, "username", None) else client_address()
    if limiter.allow(who):
        return None
    r = text_response(429, "Too Many Requests")
    r.headers["Retry-After"] = str(limiter.retry_after(who))
    return r


_chores = []


def every(millis, chore):
    """Runs ``chore(session)`` at most once per ``millis``, before a request:
    the Java server's ``@Scheduled`` jobs."""
    _chores.append([millis, chore, clock.wall()])


def _run_chores(s):
    now = clock.wall()
    for c in _chores:
        if now - c[2] >= c[0]:
            c[2] = now
            c[1](s)


_local = threading.local()


def after_commit(s, fn):
    """``Transactions.registerSynchronization``'s ``afterCommit``: ``fn(s)``
    runs once the request's transaction is committed, in a new one. Outside a
    request nothing is pending, and it runs at once."""
    pending = getattr(_local, "pending", None)
    if pending is None:
        fn(s)
    else:
        pending.append(fn)


def _run_after_commit(s, pending):
    for fn in pending:
        try:
            fn(s)
            s.commit()
        except Exception as failed:
            s.rollback()
            sys.stderr.write("[after commit] %s\n" % failed)


def endpoint(auth="user", limit=None):
    def wrap(view):
        def run(*args, **kwargs):
            from parley import security
            g.username = None
            taken = db.begin_exclusive()
            s = db.session()
            pending = _local.pending = []
            try:
                if auth is not None:
                    role = {"user": None, "admin": "ADMIN"}[auth]
                    refused = security.authenticate(s, role)
                    if refused is not None:
                        return refused
                if limit is not None:
                    # One limiter per path pattern (``/api/transfers/**``),
                    # shared by every route under it as the Java server's is.
                    over = limited(limit[0], limit[1], limit[2], limit[3])
                    if over is not None:
                        return over
                _run_chores(s)
                value = view(s, *args, **kwargs)
                s.commit()
                _local.pending = None
                _run_after_commit(s, pending)
                if isinstance(value, Response):
                    return value
                return json_response(value)
            except Status as e:
                s.rollback()
                return text_response(e.code, e.reason)
            except Exception:
                s.rollback()
                raise
            finally:
                _local.pending = None
                s.close()
                db.end_exclusive(taken)

        run.__name__ = view.__name__
        return run

    return wrap
