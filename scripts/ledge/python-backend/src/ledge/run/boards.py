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
"""``Boards``: leaderboards, the daily challenge and the ghost to race.

A board keeps each player's best run, leaves out benched players, and for
the FRIENDS period keeps only the asker and the people they follow.
"""
from sqlalchemy import select

from ledge import clock, levels
from ledge.account import accounts
from ledge.domain import Friend, Profile, ScoreRun
from ledge.run import daily_seeds, modes
from ledge.web import Status

TOP = 50

BEST_FIRST = (ScoreRun.score.desc(), ScoreRun.ticks.asc(), ScoreRun.created_at.asc(), ScoreRun.id.asc())


def runs_board(s, level, daily, since):
    """``ScoreRunRepository.board``."""
    return s.scalars(select(ScoreRun).where(ScoreRun.level == level, ScoreRun.daily == (1 if daily else 0),
                                            ScoreRun.struck == 0, ScoreRun.created_at >= since)
                     .order_by(*BEST_FIRST)).all()


def best_of(s, username, level):
    """``ScoreRunRepository.bestOf``: a player's best ranked run, or None."""
    return s.scalars(select(ScoreRun).where(ScoreRun.username == username, ScoreRun.level == level,
                                            ScoreRun.daily == 0, ScoreRun.struck == 0)
                     .order_by(*BEST_FIRST).limit(1)).first()


def leaderboard(s, asker, level, period):
    level_id = levels.IDS[modes.level(level)]
    return board(s, asker, level_id, False, modes.period(period))[:TOP]


def rank(s, username, level):
    for row in board(s, username, level, False, modes.ALL):
        if row["me"]:
            return row["rank"]
    return 0


def daily(s, asker):
    now = clock.now()
    level = levels.IDS[levels.daily_level(clock.day_of(now) // clock.DAY)]
    today = board(s, asker, level, True, modes.TODAY)
    mine = 0
    for row in today:
        if row["me"]:
            mine = row["score"]
    top = today[0] if today else None
    # DailyDto(date, level, seed, myBest, topScore, topName, players)
    return {"date": clock.date(now), "level": level, "seed": daily_seeds.seed_of(s, now), "myBest": mine,
            "topScore": 0 if top is None else top["score"], "topName": None if top is None else top["displayName"],
            "players": len(today)}


def ghost(s, asker, level, username):
    level_id = levels.IDS[modes.level(level)]
    best = None
    if not username:
        for r in runs_board(s, level_id, False, 0):
            p = s.get(Profile, r.username)
            if p is not None and not accounts.is_benched(p):
                best = r
                break
    else:
        owner = s.get(Profile, username)
        if username != asker and (owner is None or accounts.is_benched(owner)):
            raise Status(404, "No run to race yet")
        best = best_of(s, username, level_id)
    if best is None:
        raise Status(404, "No run to race yet")
    p = s.get(Profile, best.username)
    # GhostDto(level, username, displayName, seed, log, ticks, score)
    return {"level": level_id, "username": best.username,
            "displayName": best.username if p is None else p.display_name, "seed": best.seed,
            "log": best.log, "ticks": best.ticks, "score": best.score}


def board(s, asker, level, daily_board, period):
    now = clock.now()
    since = clock.week_of(now) if period == modes.WEEK else clock.day_of(now) if period == modes.TODAY else 0
    circle = None
    if period == modes.FRIENDS:
        circle = {asker}
        for f in s.scalars(select(Friend).where(Friend.username == asker)).all():
            circle.add(f.friend)
    seen = set()
    out = []
    for r in runs_board(s, level, daily_board, since):
        who = r.username
        if who in seen or (circle is not None and who not in circle):
            continue
        seen.add(who)
        p = s.get(Profile, who)
        if p is None or accounts.is_benched(p):
            continue
        # LeaderDto(rank, username, displayName, score, ticks, scarf, me)
        out.append({"rank": len(out) + 1, "username": who, "displayName": p.display_name, "score": r.score,
                    "ticks": r.ticks, "scarf": p.scarf, "me": who == asker})
    return out
