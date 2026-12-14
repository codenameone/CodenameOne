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
"""``GameEndpoint``: ``GameApi``'s routes.

Only the runner pick is ported so far (``AccountTest`` covers it); the
races, leaderboards, scores, daily, challenges, crews and reports are
slices (b) and (d), see SLICES.md.
"""
from flask import Blueprint

from dash.account import lists
from dash.domain import Profile
from dash.shop import catalog
from dash.web import Status, body, caller, endpoint, string

bp = Blueprint("game", __name__)


def _profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p


@bp.route("/api/runner", methods=["GET"])
@endpoint()
def runner(s):
    return {"runner": _profile(s, caller()).runner}


@bp.route("/api/runner", methods=["POST"])
@endpoint()
def save_runner(s):
    """The runner is a look, never an advantage: every runner has the same
    physics. Only one the player owns may be picked."""
    id = string(body(), "runner")
    p = _profile(s, caller())
    if id is None or not catalog.is_runner(id) or (id != catalog.FREE_RUNNER
                                                    and id not in lists.split(p.owned)):
        raise Status(400, "You do not own that runner")
    p.runner = id
    return {"runner": id}
