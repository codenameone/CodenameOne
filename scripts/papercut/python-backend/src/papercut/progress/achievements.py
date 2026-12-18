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
from sqlalchemy import distinct, func, select

from papercut.account import lists
from papercut.domain import Profile, ScoreRun
from papercut.run import modes
from papercut.web import caller, endpoint

bp = Blueprint("progress", __name__)


def of(s, username):
    # Aggregated in SQL: a veteran's history is thousands of runs.
    standing = (ScoreRun.username == username, ScoreRun.struck == 0)
    played, longest, best_multiplier = s.execute(
        select(func.count(), func.coalesce(func.max(ScoreRun.seconds), 0),
               func.coalesce(func.max(ScoreRun.peak_multiplier), 0)).where(*standing)).one()
    best_classic = 0
    best_gates = 0
    for mode, score, gates in s.execute(select(ScoreRun.mode, func.max(ScoreRun.score), func.max(ScoreRun.gates))
                                        .where(*standing).group_by(ScoreRun.mode)).all():
        if mode == modes.CLASSIC:
            best_classic = int(score or 0)
        if mode == modes.FOLD:
            best_gates = int(gates or 0)
    daily_days = s.scalar(select(func.count(distinct(ScoreRun.day))).where(
        ScoreRun.mode == modes.DAILY, *standing)) or 0
    p = s.get(Profile, username)
    papers = 0 if p is None else len(lists.split(p.owned))
    return [
        _goal("first-cut", "First Cut", "Finish a run", int(played), 1),
        _goal("classic-100k", "Sharp", "Score 100,000 in a classic run", best_classic, 100000),
        _goal("classic-500k", "Razor", "Score 500,000 in a classic run", best_classic, 500000),
        _goal("fold-25", "Origamist", "Pass 25 gates in one fold run", best_gates, 25),
        _goal("survive-3m", "Tough Paper", "Survive 3 minutes", int(longest), 180),
        _goal("daily-10", "Regular", "Play 10 dailies", int(daily_days), 10),
        _goal("multiplier-20", "In the Margin", "Reach the x20 multiplier", int(best_multiplier), 20),
        _goal("papers-3", "Stationer", "Own 3 papers", papers, 3),
    ]


def _goal(goal_id, name, description, value, goal):
    # AchievementDto(id, name, description, unlocked, progress, goal)
    return {"id": goal_id, "name": name, "description": description, "unlocked": value >= goal,
            "progress": min(value, goal), "goal": goal}


@bp.route("/api/achievements", methods=["GET"])
@endpoint()
def achievements(s):
    return of(s, caller())
