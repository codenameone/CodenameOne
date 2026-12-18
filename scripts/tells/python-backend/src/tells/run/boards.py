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
"""``Boards``: leaderboards and the daily table.

A board ranks each eligible player by their best standing run since the
period began: highest score, then earliest, then lowest id. The database
picks those best runs (``ScoreRunRepository``'s queries, built here with
``select``), so a board costs its page and not every run of the mode, and
it leaves out banned and suspended accounts. The FRIENDS period keeps only
the asker and the people they follow.
"""
from sqlalchemy import and_, exists, func, or_, select
from sqlalchemy.orm import aliased

from tells import clock
from tells.domain import Friend, Profile, ScoreRun
from tells.run import daily_seeds, modes

TOP = 50

BEST_FIRST = (ScoreRun.score.desc(), ScoreRun.created_at.asc(), ScoreRun.id.asc())


def _eligible_best(mode, since, now):
    """The predicate every board query repeats: a standing run of ``mode``
    since ``since``, of an account on the board, that none of the same
    player's standing runs ranks ahead of."""
    o = aliased(ScoreRun)
    ahead = exists().where(o.username == ScoreRun.username, o.mode == ScoreRun.mode, o.struck == 0,
                           o.created_at >= since,
                           or_(o.score > ScoreRun.score,
                               and_(o.score == ScoreRun.score,
                                    or_(o.created_at < ScoreRun.created_at,
                                        and_(o.created_at == ScoreRun.created_at, o.id < ScoreRun.id)))))
    benched_free = select(Profile.username).where(Profile.banned == 0, Profile.suspended_until <= now)
    return and_(ScoreRun.mode == mode, ScoreRun.struck == 0, ScoreRun.created_at >= since,
                ScoreRun.username.in_(benched_free), ~ahead)


def best_runs(s, mode, since, now, limit, among=None):
    """``best`` / ``bestAmong``: each eligible player's best run, in board
    order. ``among`` is a player whose friends (and who) are kept; the
    friend set is a subquery rather than a bound list."""
    q = select(ScoreRun).where(_eligible_best(mode, since, now))
    if among is not None:
        q = q.where(or_(ScoreRun.username == among,
                        ScoreRun.username.in_(select(Friend.friend).where(Friend.username == among))))
    return s.scalars(q.order_by(*BEST_FIRST).limit(limit)).all()


def best_of(s, mode, since, now, username):
    """``bestOf``: a player's best run on the board, or None."""
    return s.scalars(select(ScoreRun).where(_eligible_best(mode, since, now), ScoreRun.username == username)
                     .limit(1)).first()


def count_best(s, mode, since, now):
    return s.scalar(select(func.count()).select_from(ScoreRun).where(_eligible_best(mode, since, now)))


def count_ahead(s, mode, since, now, score, at, run_id):
    return s.scalar(select(func.count()).select_from(ScoreRun).where(
        _eligible_best(mode, since, now),
        or_(ScoreRun.score > score,
            and_(ScoreRun.score == score,
                 or_(ScoreRun.created_at < at, and_(ScoreRun.created_at == at, ScoreRun.id < run_id))))))


def leaderboard(s, asker, mode, period):
    return board(s, asker, modes.mode(mode), modes.period(period), TOP)


def rank(s, username, mode):
    """Where ``username`` stands on the all-time board of ``mode``; 0 when
    not on it. Counted in SQL, since every run submit asks."""
    now = clock.now()
    r = best_of(s, mode, 0, now, username)
    if r is None:
        return 0
    return int(count_ahead(s, mode, 0, now, r.score, r.created_at, r.id)) + 1


def daily(s, asker):
    now = clock.now()
    since = clock.day_of(now)
    today = board(s, asker, modes.DAILY, modes.TODAY, 1)
    me = best_of(s, modes.DAILY, since, now, asker)
    mine = 0 if me is None else me.score
    top = today[0] if today else None
    # DailyDto(date, seed, myBest, topScore, topName, players)
    return {"date": clock.date(now), "seed": daily_seeds.seed_of(s, now), "myBest": mine,
            "topScore": 0 if top is None else top["score"],
            "topName": None if top is None else top["displayName"],
            "players": int(count_best(s, modes.DAILY, since, now))}


def board(s, asker, mode, period, limit):
    """The first ``limit`` rows of the board, ranked."""
    now = clock.now()
    since = clock.week_of(now) if period == modes.WEEK else clock.day_of(now) if period == modes.TODAY else 0
    best = best_runs(s, mode, since, now, limit, asker if period == modes.FRIENDS else None)
    names = [r.username for r in best]
    profile_of = {}
    if names:
        for p in s.scalars(select(Profile).where(Profile.username.in_(names))).all():
            profile_of[p.username] = p
    out = []
    for r in best:
        who = r.username
        p = profile_of.get(who)
        if p is None:
            continue
        # LeaderDto(rank, username, displayName, score, cardBack, me)
        out.append({"rank": len(out) + 1, "username": who, "displayName": p.display_name, "score": r.score,
                    "cardBack": p.card_back, "me": who == asker})
    return out
