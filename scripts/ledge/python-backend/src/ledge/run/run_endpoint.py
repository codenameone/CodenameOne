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

from ledge.run import boards, runs
from ledge.web import body, caller, endpoint, number, string

bp = Blueprint("run", __name__)


@bp.route("/api/runs/start", methods=["POST"])
@endpoint(limit=(240, 3600, "principal"))
def start(s):
    return runs.start(s, caller(), string(body(), "level"))


@bp.route("/api/runs", methods=["POST"])
@endpoint(limit=(240, 3600, "principal"))
def submit(s):
    b = body()
    if b is None:
        return runs.submit(s, caller(), None, None, 0, 0)
    return runs.submit(s, caller(), string(b, "token"), string(b, "log"), number(b, "ticks"), number(b, "hash"))


@bp.route("/api/leaderboard", methods=["GET"])
@endpoint()
def leaderboard(s):
    return boards.leaderboard(s, caller(), request.args.get("level"), request.args.get("period"))


@bp.route("/api/ghost", methods=["GET"])
@endpoint()
def ghost(s):
    return boards.ghost(s, caller(), request.args.get("level"), request.args.get("username"))


@bp.route("/api/daily", methods=["GET"])
@endpoint()
def daily(s):
    return boards.daily(s, caller())
