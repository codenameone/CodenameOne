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
"""``RunEndpoint``: ``RunApi``'s routes."""
from flask import Blueprint, request

from tells.run import boards, runs
from tells.web import Status, body, caller, endpoint, number, string

bp = Blueprint("run", __name__)

INT_MAX = 2 ** 31 - 1


def _int(b, name):
    """An ``int`` field of a record: a number past 32 bits is not one."""
    v = number(b, name)
    if v > INT_MAX or v < -INT_MAX - 1:
        raise Status(400, "%s is out of range" % name)
    return v


@bp.route("/api/runs/start", methods=["POST"])
@endpoint()
def start(s):
    return runs.start(s, caller(), string(body(), "mode"))


@bp.route("/api/runs", methods=["POST"])
@endpoint()
def submit(s):
    b = body()
    if b is None:
        return runs.submit(s, caller(), None)
    # RunDto(token, mode, score, hands, wins, seconds, faceScore)
    return runs.submit(s, caller(), {"token": string(b, "token"), "mode": string(b, "mode"),
                                     "score": number(b, "score"), "hands": _int(b, "hands"),
                                     "wins": _int(b, "wins"), "seconds": _int(b, "seconds"),
                                     "faceScore": _int(b, "faceScore")})


@bp.route("/api/leaderboard", methods=["GET"])
@endpoint()
def leaderboard(s):
    return boards.leaderboard(s, caller(), request.args.get("mode"), request.args.get("period"))


@bp.route("/api/daily", methods=["GET"])
@endpoint()
def daily(s):
    return boards.daily(s, caller())
