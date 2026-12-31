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
  account, else 401), ``"dispatcher"`` or ``"admin"`` (also the DISPATCHER
  or ADMIN role, else 403: ``/api/dispatch/**`` and ``/api/admin/**``).
- ``limit``: ``(requests, seconds, key)``, ``key`` "ip" or "principal",
  answering 429 past it (Spring's ``rateLimit``).
- one SQLAlchemy session per request, committed when the view returns and
  rolled back when it raises: ``@Transactional``.
- ``Status(code, reason)`` raised anywhere becomes that status with the
  reason as a ``text/plain`` body, as ``ResponseStatusException`` did.
- the view returns plain data, written as JSON with its keys in the order
  the view built them (the order of the Java records' fields).
"""
import json

from flask import Response, g, request

from fieldline import clock, db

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
    r = Response(json.dumps(value, separators=(",", ":")), status=code, content_type="application/json")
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
    if not _storable(value):
        raise Status(400, "That request body is not JSON")
    return value


def _storable(body):
    """Whether the database can hold what a body says: Python reads ``NaN``,
    numbers of any size and half a character, which JSON has no meaning for,
    and PostgreSQL keeps no text with a NUL in it."""
    # Not by recursion: a short body can be nested deeper than the stack.
    left = [body]
    while left:
        value = left.pop()
        if isinstance(value, dict):
            left.extend(value.keys())
            left.extend(value.values())
        elif isinstance(value, list):
            left.extend(value)
        elif not _is_storable(value):
            return False
    return True


def _is_storable(value):
    if isinstance(value, str):
        try:
            value.encode("utf-8")
        except UnicodeEncodeError:
            return False
        return "\0" not in value
    if isinstance(value, float):
        return abs(value) <= 1.7976931348623157e308
    if isinstance(value, int):
        return -(1 << 63) <= value < 1 << 63
    return True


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
    if not -(1 << 63) <= v < 1 << 63:
        raise Status(400, "%s is out of range" % name)
    return int(v)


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
    """``InMemoryRateLimiter``: ``count`` requests per key in each window of
    ``seconds``."""

    def __init__(self, count, seconds):
        self.count = count
        self.millis = seconds * 1000
        self.windows = {}

    def allow(self, key):
        now = clock.wall()
        start, used = self.windows.get(key, (0, 0))
        if now - start >= self.millis:
            start, used = now, 0
        if used >= self.count:
            return False
        self.windows[key] = (start, used + 1)
        if len(self.windows) > 10000:
            self.windows = {k: v for k, v in self.windows.items() if now - v[0] < self.millis}
        return True


_limiters = {}


def reset_for_tests():
    """Forgets every rate limiter's count."""
    _limiters.clear()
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


def endpoint(auth="user", limit=None):
    def wrap(view):
        def run(*args, **kwargs):
            from fieldline import security
            g.username = None
            if limit is not None:
                # Keyed by the route, never the path: one limiter covers
                # /jobs/{id}/photos for every id, as the Java server's does.
                key = (view.__module__, view.__name__, limit[0], limit[1], limit[2])
                limiter = _limiters.get(key)
                if limiter is None:
                    limiter = RateLimiter(limit[0], limit[1])
                    _limiters[key] = limiter
            taken = db.begin_exclusive()
            s = db.session()
            try:
                if auth is not None:
                    refused = security.authenticate(s, None if auth == "user" else auth.upper())
                    if refused is not None:
                        return refused
                if limit is not None:
                    who = g.username if limit[2] == "principal" and g.username else client_address()
                    if not limiter.allow(who):
                        return text_response(429, "Too many requests; try again later")
                _run_chores(s)
                value = view(s, *args, **kwargs)
                s.commit()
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
                s.close()
                db.end_exclusive(taken)

        run.__name__ = view.__name__
        return run

    return wrap
