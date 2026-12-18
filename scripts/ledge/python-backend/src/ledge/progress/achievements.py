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

from ledge import levels
from ledge.domain import Profile, ScoreRun
from ledge.progress import progress
from ledge.web import caller, endpoint

bp = Blueprint("progress", __name__)


def of(s, username):
    dailies = s.scalar(select(func.count()).select_from(ScoreRun).where(
        ScoreRun.username == username, ScoreRun.daily == 1, ScoreRun.struck == 0)) or 0
    p = s.get(Profile, username)
    prog = progress.EMPTY if p is None else p.progress
    coins = 0 if p is None else p.coins
    return [
        _goal("first-clear", "First Light", "Reach the exit of any level", progress.cleared(prog), 1),
        _goal("clear-10", "Climber", "Clear 10 levels", progress.cleared(prog), 10),
        _goal("world-1-3star", "Meadow Master", "Earn three stars on every level of world 1",
              _world_stars(prog, "1-"), _world_goal("1-")),
        _goal("stars-all", "Star Collector", "Earn every star", progress.stars(prog), 3 * len(levels.IDS)),
        _goal("coins-100", "Pocket Money", "Hold 100 coins", coins, 100),
        _goal("daily-1", "Daily Climber", "Play a daily challenge", dailies, 1),
    ]


def _world_stars(prog, prefix):
    return sum(progress.at(prog, i) for i in range(len(levels.IDS)) if levels.IDS[i].startswith(prefix))


def _world_goal(prefix):
    return sum(3 for i in levels.IDS if i.startswith(prefix))


def _goal(goal_id, name, description, value, goal):
    # AchievementDto(id, name, description, unlocked, progress, goal)
    return {"id": goal_id, "name": name, "description": description, "unlocked": value >= goal,
            "progress": min(value, goal), "goal": goal}


@bp.route("/api/achievements", methods=["GET"])
@endpoint()
def achievements(s):
    return of(s, caller())
