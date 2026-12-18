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
"""``FeedCaching``: what a cache may keep of each read, as headers.

A feed's head moves every few seconds; a page below a cursor older than a
minute never changes (posts only arrive at the head, and a removed post is
still listed, as removed); a body is purged by key when it is taken down.
Anything that depends on who is asking is private.
"""
from flask import request

SETTLE_MILLIS = 60000

NEVER_CHANGES = "public, max-age=3600, s-maxage=31536000"
HEAD = "public, max-age=5, s-maxage=5, stale-while-revalidate=30"
RANKED = "public, max-age=30, s-maxage=30, stale-while-revalidate=60"
BODIES = "public, max-age=60, s-maxage=300, stale-while-revalidate=60"
COUNTS = "public, max-age=10, s-maxage=10, stale-while-revalidate=20"
SETTINGS = "public, max-age=30, s-maxage=30, stale-while-revalidate=300"
MINE = "private, no-store"
PERSONAL = "private, max-age=10"


def after_request(response):
    """The ``postHandle`` of the Java interceptor: sets the policy of a
    successful read of the API."""
    if response is None or response.status_code != 200 or request.method != "GET":
        return response
    if not request.path.startswith("/api/"):
        return response
    target = request.path
    if request.query_string:
        target += "?" + request.query_string.decode("latin-1")
    from plaza import clock
    pol = policy(target, request.headers.get("Authorization") is not None, clock.wall())
    if pol is None:
        return response
    response.headers["Cache-Control"] = pol
    if pol.startswith("public"):
        response.headers["Vary"] = "Authorization"
    names = tags(target)
    if names is not None:
        response.headers["Surrogate-Key"] = names
        response.headers["Cache-Tag"] = names.replace(" ", ",")
    return response


def policy(target, signed_in, now):
    path = _path(target)
    if path == "/api/network":
        return SETTINGS
    if (path == "/api/feed/home" or path == "/api/feed/saved" or path == "/api/posts/mine"
            or path.startswith("/api/notifications") or path.startswith("/api/people/requests")):
        return MINE
    if path == "/api/feed/ranked":
        return RANKED
    public_only = path == "/api/feed/latest" or path.startswith("/api/feed/tag/")
    per_reader = path.startswith("/api/feed/user/") or path.startswith("/api/feed/group/")
    if public_only or per_reader:
        if per_reader and signed_in:
            return PERSONAL
        return NEVER_CHANGES if settled(_query(target, "before"), now) else HEAD
    if path == "/api/posts/counts":
        return COUNTS
    if path == "/api/posts" or path.endswith("/comments"):
        return PERSONAL if signed_in else BODIES
    if path.startswith("/api/people") or path.startswith("/api/groups"):
        return PERSONAL if signed_in else SETTINGS
    return None


def settled(before, now):
    """Whether a cursor is old enough that the page below it is final."""
    if before is None or len(before) < 12:
        return False
    made = 0
    for i in range(12):
        c = before[i]
        if c not in "0123456789abcdefABCDEF":
            return False
        made = made * 16 + int(c, 16)
    return now - made > SETTLE_MILLIS


def tags(target):
    path = _path(target)
    if path == "/api/posts":
        ids = _query(target, "ids")
        if ids is None:
            return None
        out = [key(part) for part in ids.split(",") if len(part) > 0]
        return " ".join(out) if out else None
    if path.startswith("/api/posts/") and path.endswith("/comments"):
        return key(path[len("/api/posts/"):len(path) - len("/comments")])
    return None


def key(post_id):
    return "post-" + post_id


def media_key(media_id):
    return "media-" + media_id


def _path(target):
    q = target.find("?")
    return target if q < 0 else target[:q]


def _query(target, name):
    q = target.find("?")
    if q < 0:
        return None
    query = target[q + 1:]
    for part in query.split("&"):
        eq = part.find("=")
        if eq > 0 and part[:eq] == name:
            return part[eq + 1:].replace("%2C", ",").replace("%2c", ",")
    return None
