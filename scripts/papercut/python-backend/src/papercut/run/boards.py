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
"""``Boards``: the leaderboards and the daily sheet.

A board keeps each player's best run of a mode within the period, leaves
out benched players, and for the FRIENDS period keeps only the asker and the
people they follow. The database picks each player's best run and ranks it
(``ScoreRunRepository.best``, ``bestAmong``, ``countAhead``), so a board
reads the rows it shows, however many runs the table holds.
"""
from sqlalchemy import and_, func, or_, select
from sqlalchemy.orm import aliased

from papercut import clock
from papercut.domain import Friend, Profile, ScoreRun
from papercut.run import daily_seeds, modes

TOP = 50

BEST_FIRST = (ScoreRun.score.desc(), ScoreRun.created_at.asc(), ScoreRun.id.asc())


def _standing(mode, since, now):
    """The WHERE of every board query: ``mode``'s standing runs since
    ``since`` by a player not benched at ``now``, each its player's best --
    no run of the same player in the window ranks ahead of it."""
    o = aliased(ScoreRun)
    ahead = select(o.id).where(
        o.username == ScoreRun.username, o.mode == ScoreRun.mode, o.struck == 0, o.created_at >= since,
        or_(o.score > ScoreRun.score,
            and_(o.score == ScoreRun.score,
                 or_(o.created_at < ScoreRun.created_at,
                     and_(o.created_at == ScoreRun.created_at, o.id < ScoreRun.id)))))
    playing = select(Profile.username).where(Profile.banned == 0, Profile.suspended_until <= now)
    return (ScoreRun.mode == mode, ScoreRun.struck == 0, ScoreRun.created_at >= since,
            ScoreRun.username.in_(playing), ~ahead.exists())


def best(s, mode, since, now, limit, among_of=None):
    """``best``/``bestAmong``: the first ``limit`` players' best runs."""
    q = select(ScoreRun).where(*_standing(mode, since, now))
    if among_of is not None:
        friends = select(Friend.friend).where(Friend.username == among_of)
        q = q.where(or_(ScoreRun.username == among_of, ScoreRun.username.in_(friends)))
    return s.scalars(q.order_by(*BEST_FIRST).limit(limit)).all()


def count_best(s, mode, since, now):
    return s.scalar(select(func.count()).select_from(ScoreRun).where(*_standing(mode, since, now))) or 0


def best_of(s, mode, since, now, username):
    return s.scalars(select(ScoreRun).where(*_standing(mode, since, now), ScoreRun.username == username)
                     .limit(1)).first()


def leaderboard(s, asker, mode, period):
    return board(s, asker, modes.mode(mode), modes.period(period), TOP)


def rank(s, username, mode):
    """Where ``username`` stands on the all-time board of ``mode``; 0 when
    not on it. Counted in SQL -- the players whose best ranks ahead -- since
    every run submit asks."""
    now = clock.now()
    r = best_of(s, mode, 0, now, username)
    if r is None:
        return 0
    ahead = s.scalar(select(func.count()).select_from(ScoreRun).where(
        *_standing(mode, 0, now),
        or_(ScoreRun.score > r.score,
            and_(ScoreRun.score == r.score,
                 or_(ScoreRun.created_at < r.created_at,
                     and_(ScoreRun.created_at == r.created_at, ScoreRun.id < r.id)))))) or 0
    return ahead + 1


def daily(s, asker):
    now = clock.now()
    since = clock.day_of(now)
    today = board(s, asker, modes.DAILY, modes.TODAY, 1)
    me = best_of(s, modes.DAILY, since, now, asker)
    top = today[0] if today else None
    # DailyDto(date, seed, myBest, topScore, topName, players)
    return {"date": clock.date(now), "seed": daily_seeds.seed_of(s, now), "myBest": 0 if me is None else me.score,
            "topScore": 0 if top is None else top["score"], "topName": None if top is None else top["displayName"],
            "players": count_best(s, modes.DAILY, since, now)}


def board(s, asker, mode, period, limit):
    """The first ``limit`` rows of the board, ranked: ``limit`` runs and
    their profiles, in one batch."""
    now = clock.now()
    since = clock.week_of(now) if period == modes.WEEK else clock.day_of(now) if period == modes.TODAY else 0
    runs = best(s, mode, since, now, limit, asker if period == modes.FRIENDS else None)
    names = [r.username for r in runs]
    profile_of = {}
    if names:
        for p in s.scalars(select(Profile).where(Profile.username.in_(names))).all():
            profile_of[p.username] = p
    out = []
    for r in runs:
        p = profile_of.get(r.username)
        if p is None:
            continue
        # LeaderDto(rank, username, displayName, score, quill, me)
        out.append({"rank": len(out) + 1, "username": r.username, "displayName": p.display_name,
                    "score": r.score, "quill": p.quill, "me": r.username == asker})
    return out
