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
"""``Achievements``: ``ProgressApi``, the goals the app shows."""
from flask import Blueprint
from sqlalchemy import func, select

from tells.account import lists
from tells.domain import Profile, ScoreRun
from tells.run import modes
from tells.web import caller, endpoint

bp = Blueprint("progress", __name__)


def _num(v):
    return 0 if v is None else int(v)


def of(s, username):
    # Aggregated in SQL: a veteran's history is thousands of runs.
    standing = (ScoreRun.username == username, ScoreRun.struck == 0)
    played, longest, best_face = s.execute(select(
        func.count(), func.coalesce(func.max(ScoreRun.seconds), 0),
        func.coalesce(func.max(ScoreRun.face_score), 0)).select_from(ScoreRun).where(*standing)).one()
    best_solo = 0
    best_wins = 0
    for mode, score, wins in s.execute(select(ScoreRun.mode, func.max(ScoreRun.score), func.max(ScoreRun.wins))
                                       .where(*standing).group_by(ScoreRun.mode)).all():
        if mode == modes.SOLO:
            best_solo = _num(score)
        if mode == modes.TRAINER:
            best_wins = _num(wins)
    daily_days = _num(s.scalar(select(func.count(func.distinct(ScoreRun.day))).where(
        ScoreRun.username == username, ScoreRun.mode == modes.DAILY, ScoreRun.struck == 0)))
    p = s.get(Profile, username)
    cosmetics = 0 if p is None else len(lists.split(p.owned))
    outlasted = 0 if p is None else p.best_royale
    return [
        _goal("ante-up", "Ante Up", "Finish a session", _num(played), 1),
        _goal("solo-3000", "Chip Leader", "End a solo session with 3,000 chips", best_solo, 3000),
        _goal("solo-6000", "Table Captain", "Take every chip at a solo table", best_solo, 6000),
        _goal("trainer-10", "Stone Cold", "Win 10 hands in one trainer session", best_wins, 10),
        _goal("face-90", "Poker Face", "Score 90 for your poker face", _num(best_face), 90),
        _goal("grind-10m", "Grinder", "Play for 10 minutes straight", _num(longest), 600),
        _goal("daily-10", "Regular", "Play 10 Daily Deals", daily_days, 10),
        _goal("royale-10", "Survivor", "Outlast 10 players in a royale", outlasted, 10),
        _goal("cosmetics-3", "High Roller", "Own 3 cosmetics", cosmetics, 3),
    ]


def _goal(goal_id, name, description, value, goal):
    # AchievementDto(id, name, description, unlocked, progress, goal)
    return {"id": goal_id, "name": name, "description": description, "unlocked": value >= goal,
            "progress": min(value, goal), "goal": goal}


@bp.route("/api/achievements", methods=["GET"])
@endpoint()
def achievements(s):
    return of(s, caller())
