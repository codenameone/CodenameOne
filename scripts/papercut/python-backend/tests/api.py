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
"""``Api``: what the tests share -- players, tokens, tickets and runs.

The Java tests sign their requests with a JWT made for the test
(``jwt().subject(...)``); these mint a real access token instead, the one
``/oauth2/token`` would hand out.
"""
import json

from papercut import clock, db, security
from papercut.account import accounts
from papercut.run import boards, runs

PASSWORD = "a-long-password"


def player(name):
    """A fresh player of the test's own, so no test meets what another left."""
    s = db.session()
    try:
        username = accounts.register(s, name + "@test.example", PASSWORD, name)["username"]
        s.commit()
        return username
    finally:
        s.close()


def admin(name):
    """A player given the ADMIN role, as ``asAdmin`` claims it."""
    username = player(name)
    make_admin(username)
    return username


def make_admin(username):
    s = db.session()
    try:
        a = s.get(security.Account, username)
        a.roles = "PLAYER,ADMIN"
        s.commit()
    finally:
        s.close()


def headers(username):
    return {"Authorization": "Bearer " + security.access_token(username, "openid profile")}


def get(client, path, who, **query):
    return client.get(path, query_string=query, headers=headers(who) if who else {})


def post(client, path, who, body=None):
    raw = body if isinstance(body, str) else json.dumps(body) if body is not None else ""
    return client.post(path, data=raw, content_type="application/json", headers=headers(who) if who else {})


def ok(response):
    assert response.status_code == 200, (response.status_code, response.get_data(as_text=True))
    return json.loads(response.get_data(as_text=True))


def ticket(client, who, mode):
    """A ticket for ``mode``, as the app asks before a run."""
    return ok(post(client, "/api/runs/start", who, {"mode": mode}))["token"]


def submit(client, who, mode, score, seconds):
    """Plays one plausible run of ``mode`` scoring ``score`` over ``seconds``."""
    return played(client, who, mode, score, score // 2000 + 10, 0, seconds, 5)


def played(client, who, mode, score, kills, gates, seconds, multiplier):
    """A run with every number given, played for as long as it claims: the
    server refuses a run longer than the time since its ticket was issued."""
    token = ticket(client, who, mode)
    clock.shift_for_tests(seconds * 1000)
    try:
        return ok(post(client, "/api/runs", who, run(token, mode, score, kills, gates, seconds, multiplier)))
    finally:
        clock.shift_for_tests(0)


def run(token, mode, score, kills, gates, seconds, multiplier):
    return {"token": token, "mode": mode, "score": score, "kills": kills, "gates": gates, "seconds": seconds,
            "peakMultiplier": multiplier}


def accept(who, mode, score, kills, gates, seconds, multiplier, when):
    """``Runs.accept`` called directly, as the Java tests do: a run stored
    and paid for at ``when``."""
    s = db.session()
    try:
        result = runs.accept(s, who, mode, run(None, mode, score, kills, gates, seconds, multiplier), when)
        s.commit()
        return result
    finally:
        s.close()


def rank(who, mode):
    s = db.session()
    try:
        return boards.rank(s, who, mode)
    finally:
        s.close()


def count(board, username):
    return sum(1 for row in board if row["username"] == username)
