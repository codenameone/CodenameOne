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

The runner pick (slice a) and the leaderboards, scores, ghost, daily and
crews (slice b) are ported, and a leaderboard run's or a race's replay;
the reports are slice (c); the history and the challenges are slice (d).
"""
from flask import Blueprint, request
from sqlalchemy import select

from dash import rules
from dash.account import lists
from dash.domain import Profile, RaceEntry, RaceRecord
from dash.game import challenges
from dash.forge import levels, scores
from dash.shop import catalog
from dash.social import crews
from dash.admin import flags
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


def _limit():
    """``@Query int limit``: 0 when absent, 400 when not a number."""
    raw = request.args.get("limit")
    if raw is None or raw == "":
        return 0
    try:
        return int(raw)
    except ValueError:
        raise Status(400, "limit is not a number")


@bp.route("/api/leaderboard", methods=["GET"])
@endpoint()
def leaderboard(s):
    limit = _limit()
    n = 50 if limit < 1 or limit > 100 else limit
    rows = s.scalars(select(Profile).where(Profile.banned == 0)
                     .order_by(Profile.trophies.desc(), Profile.username.asc()).limit(n)).all()
    # LeaderDto(rank, displayName, trophies, wins)
    return [{"rank": i + 1, "displayName": p.display_name, "trophies": p.trophies, "wins": p.wins}
            for i, p in enumerate(rows)]


@bp.route("/api/scores", methods=["GET"])
@endpoint()
def scores_(s):
    ref = levels.normalize(request.args.get("level"))
    if ref is None:
        raise Status(404, "No such level")
    board = request.args.get("board")
    return scores.top(s, caller(), ref, scores.ALL if board is None else board, _limit())


@bp.route("/api/ghost", methods=["GET"])
@endpoint()
def ghost(s):
    ref = levels.normalize(request.args.get("level"))
    g = None if ref is None else scores.ghost(s, caller(), ref, request.args.get("board"))
    if g is None:
        raise Status(404, "Nobody has run that board yet")
    return g


@bp.route("/api/daily", methods=["GET"])
@endpoint()
def daily(s):
    return scores.daily()


@bp.route("/api/crews", methods=["GET"])
@endpoint()
def crews_(s):
    return crews.of(s, caller())


@bp.route("/api/crews", methods=["POST"])
@endpoint()
def create_crew(s):
    return crews.create(s, caller(), string(body(), "name"))


@bp.route("/api/crews/<code>/join", methods=["POST"])
@endpoint()
def join_crew(s, code):
    return crews.join(s, caller(), code)


@bp.route("/api/crews/<code>/leave", methods=["POST"])
@endpoint()
def leave_crew(s, code):
    return crews.leave(s, caller(), code)


@bp.route("/api/races", methods=["GET"])
@endpoint()
def history(s):
    rows = s.scalars(select(RaceEntry).where(RaceEntry.username == caller())
                     .order_by(RaceEntry.ended_at.desc(), RaceEntry.id.asc()).limit(30)).all()
    return summaries(rows)


@bp.route("/api/challenges", methods=["POST"])
@endpoint()
def challenge(s):
    return challenges.create(caller())


@bp.route("/api/races/<id>", methods=["GET"])
@endpoint()
def replay(s, id):
    """A race, or a leaderboard run (its id has ``|`` in it). Anyone signed
    in may watch: replays are how players learn, and they hold nothing
    private."""
    if "|" in id:
        row = scores.by_id(s, id)
        if row is None:
            raise Status(404, "No such run")
        # ReplayDto(id, level, names, scores, replay, rulesVersion, endedAt)
        return {"id": row.id, "level": row.level, "names": [row.display_name], "scores": [row.score],
                "replay": row.replay, "rulesVersion": rules.RULES_VERSION, "endedAt": row.created_at}
    m = s.get(RaceRecord, id)
    if m is None:
        raise Status(404, "No such race")
    return {"id": m.id, "level": m.level, "names": lists.split(m.names),
            "scores": [int(v) for v in lists.split(m.scores)], "replay": m.replay,
            "rulesVersion": m.rules_version, "endedAt": m.ended_at}


def summaries(rows):
    """``RaceSummaryDto`` of each ``RaceEntry``, its keys in the record's
    order."""
    return [{"id": e.race_id, "level": e.level, "place": e.place, "runners": e.runners, "score": e.score,
             "trophyChange": e.trophy_change, "endedAt": e.ended_at, "ticks": e.ticks} for e in rows]


@bp.route("/api/reports", methods=["POST"])
@endpoint()
def report(s):
    b = body()
    if b is None:
        raise Status(400, "Nothing to report")
    return flags.report(s, caller(), string(b, "raceId"), string(b, "player"), string(b, "reason"))
