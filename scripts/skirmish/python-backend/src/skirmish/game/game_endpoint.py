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
"""``GameEndpoint``: ``GameApi``'s routes: the deck, the match history and
replays, the leaderboard, challenges and reports."""
from flask import Blueprint, request
from sqlalchemy import select

from skirmish import rules
from skirmish.account import lists
from skirmish.domain import MatchRecord, Profile
from skirmish.game import challenges
from skirmish.admin import flags
from skirmish.web import Status, body, caller, endpoint, string

bp = Blueprint("game", __name__)


def _profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p


@bp.route("/api/deck", methods=["GET"])
@endpoint()
def deck(s):
    # DeckDto(cards)
    return {"cards": lists.split(_profile(s, caller()).deck)}


@bp.route("/api/deck", methods=["POST"])
@endpoint()
def save_deck(s):
    """The deck is checked with the same rule the match itself uses."""
    b = body()
    cards = b.get("cards") if b is not None else None
    if not isinstance(cards, list) or not all(isinstance(c, str) for c in cards) or not rules.is_valid_deck(cards):
        raise Status(400, "A deck is eight different cards")
    p = _profile(s, caller())
    p.deck = lists.join(cards)
    return {"cards": cards}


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


def history_of(s, username):
    """The last 30 matches a player was in, newest first."""
    return s.scalars(select(MatchRecord).where((MatchRecord.player0 == username) | (MatchRecord.player1 == username))
                     .order_by(MatchRecord.ended_at.desc(), MatchRecord.id.asc()).limit(30)).all()


@bp.route("/api/matches", methods=["GET"])
@endpoint()
def history(s):
    me = caller()
    return summaries(me, history_of(s, me))


@bp.route("/api/challenges", methods=["POST"])
@endpoint()
def challenge(s):
    return challenges.create(caller())


@bp.route("/api/matches/<id>", methods=["GET"])
@endpoint()
def replay(s, id):
    """Anyone signed in may watch any finished match: replays are how
    players learn, and they contain nothing private."""
    m = s.get(MatchRecord, id)
    if m is None:
        raise Status(404, "No such match")
    # ReplayDto(id, player0, player1, name0, name1, result, crowns0, crowns1, replay, rulesVersion, endedAt)
    return {"id": m.id, "player0": m.player0, "player1": m.player1, "name0": m.name0, "name1": m.name1,
            "result": m.result, "crowns0": m.crowns0, "crowns1": m.crowns1, "replay": m.replay,
            "rulesVersion": m.rules_version, "endedAt": m.ended_at}


def summaries(me, rows):
    """``MatchSummaryDto`` of each ``MatchRecord``, its keys in the record's
    order."""
    out = []
    for m in rows:
        seat = 0 if me == m.player0 else 1
        result = 0 if m.result == -1 else (1 if m.result == seat else -1)
        out.append({"id": m.id, "opponent": m.player1 if seat == 0 else m.player0,
                    "opponentName": m.name1 if seat == 0 else m.name0, "result": result,
                    "myCrowns": m.crowns0 if seat == 0 else m.crowns1,
                    "theirCrowns": m.crowns1 if seat == 0 else m.crowns0,
                    "trophyChange": m.trophies0 if seat == 0 else m.trophies1, "endedAt": m.ended_at,
                    "ticks": m.ticks})
    return out


@bp.route("/api/reports", methods=["POST"])
@endpoint()
def report(s):
    b = body()
    if b is None:
        raise Status(400, "Nothing to report")
    return flags.report(s, caller(), string(b, "matchId"), string(b, "reason"))
