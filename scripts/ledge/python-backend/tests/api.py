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

from ledge import clock, db, ids, levels, security
from ledge.account import accounts
from ledge.domain import RunTicket, ScoreRun

PASSWORD = "a-long-password"


def player(name):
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
    s = db.session()
    try:
        a = s.get(security.Account, username)
        a.roles = "PLAYER,ADMIN"
        s.commit()
    finally:
        s.close()
    return username


def headers(username):
    return {"Authorization": "Bearer " + security.access_token(username, "openid profile")}


def get(client, path, who, **query):
    return client.get(path, query_string=query, headers=headers(who) if who else {})


def post(client, path, who, body=None):
    return client.post(path, data=json.dumps(body) if body is not None else "",
                       content_type="application/json", headers=headers(who) if who else {})


def ok(response):
    assert response.status_code == 200, (response.status_code, response.get_data(as_text=True))
    return json.loads(response.get_data(as_text=True))


def ticket(client, who, level):
    return ok(post(client, "/api/runs/start", who, {"level": level}))


def pinned_ticket(client, who, level):
    """A ticket whose seed is 1, the seed the recorded routes were made on."""
    token = ticket(client, who, level)["token"]
    s = db.session()
    try:
        s.get(RunTicket, token).seed = 1
        s.commit()
    finally:
        s.close()
    return token


def submit(client, who, token, log, ticks, hash_value):
    """Submits a run as if it had been played since the ticket was issued."""
    clock.shift_for_tests((ticks // levels.TICKS_PER_SECOND + 1) * 1000)
    try:
        return ok(post(client, "/api/runs", who, {"token": token, "log": log, "ticks": ticks, "hash": hash_value}))
    finally:
        clock.shift_for_tests(0)


def demo(index):
    return levels.replay(index, 1, levels.demo(index))


def play(client, who, index):
    token = pinned_ticket(client, who, levels.IDS[index])
    r = demo(index)
    return submit(client, who, token, levels.demo(index), r.ticks, r.hash)


def stored(who, level, score, ticks, when):
    s = db.session()
    try:
        r = ScoreRun(id=ids.next_id(), username=who, level=level, daily=0, score=score, ticks=ticks, stars=1,
                     seed=1, log="", day=clock.day_of(when), created_at=when, struck=0)
        s.add(r)
        s.commit()
        return r.id
    finally:
        s.close()
