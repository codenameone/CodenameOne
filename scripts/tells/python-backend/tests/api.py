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

from tells import clock, db, security
from tells.account import accounts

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


def ticket(client, who, mode):
    return ok(post(client, "/api/runs/start", who, {"mode": mode}))["token"]


def run(token, mode, score, hands, wins, seconds, face_score):
    return {"token": token, "mode": mode, "score": score, "hands": hands, "wins": wins, "seconds": seconds,
            "faceScore": face_score}


def submit(client, who, mode, score, seconds):
    token = ticket(client, who, mode)
    # The run takes as long as it says: the server refuses a run longer
    # than the time since its ticket was issued.
    clock.shift_for_tests(seconds * 1000)
    try:
        return ok(post(client, "/api/runs", who,
                       run(token, mode, score, max(1, seconds // 5), max(1, seconds // 15) if score > 1000 else 0,
                           seconds, 50)))
    finally:
        clock.shift_for_tests(0)


def played(client, who, mode, score, hands, wins, seconds, face_score):
    token = ticket(client, who, mode)
    clock.shift_for_tests(seconds * 1000)
    try:
        return ok(post(client, "/api/runs", who, run(token, mode, score, hands, wins, seconds, face_score)))
    finally:
        clock.shift_for_tests(0)
