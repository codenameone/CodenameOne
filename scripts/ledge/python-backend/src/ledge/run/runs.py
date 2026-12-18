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
"""``Runs``: tickets, and judging the runs played on them.

A run counts only if replaying its input on the server, from the ticket's
seed, reaches the exit on the tick and the state hash the app claimed, and
no faster than the time since the ticket was issued allows. A run faster
than ``FLOOR_RATIO`` of the recorded solution is kept but flagged for an
admin.
"""
import secrets

from sqlalchemy import delete, func, select

from ledge import clock, ids, levels
from ledge.admin import flags
from ledge.domain import Attempt, Profile, RunTicket, ScoreRun
from ledge.progress import progress
from ledge.run import boards, daily_seeds, modes
from ledge.web import Status

TICKET_MILLIS = 2 * 60 * 60 * 1000
MAX_COINS = 100
ATTEMPTS_PER_HOUR = 6
ATTEMPT_DAYS = 30
DAILY_BONUS = 5
FLOOR_RATIO = 0.6
MAX_STORED_LOG = min(levels.MAX_LOG_CHARS, 65535)

_floors = [None]


def start(s, username, level):
    """``POST /api/runs/start``: a RunTicketDto."""
    now = clock.now()
    daily = level is not None and level.lower() == modes.DAILY
    index = levels.daily_level(clock.day_of(now) // clock.DAY) if daily else modes.level(level)
    t = RunTicket(token=ids.next_id(), username=username, level=levels.IDS[index], daily=1 if daily else 0,
                  seed=daily_seeds.seed_of(s, now) if daily else secrets.randbits(52),
                  expires_at=now + TICKET_MILLIS, used=0)
    s.add(t)
    # RunTicketDto(token, level, daily, seed, expiresAt)
    return {"token": t.token, "level": t.level, "daily": daily, "seed": t.seed, "expiresAt": t.expires_at}


def submit(s, username, token, log, ticks, hash_value):
    """``POST /api/runs``: a RunResultDto, accepted or refused with a reason."""
    if token is None:
        raise Status(400, "No run")
    t = s.get(RunTicket, token)
    if t is None or t.username != username:
        raise Status(404, "Unknown ticket")
    if t.used:
        raise Status(409, "That ticket was already used")
    if t.expires_at < clock.now():
        raise Status(410, "That ticket has expired")
    t.used = 1
    s.flush()
    index = levels.index_of(t.level)
    issued = t.expires_at - TICKET_MILLIS
    if t.daily and clock.day_of(issued) != clock.day_of(clock.now()):
        return refused(s, username, index, "That daily challenge has ended")
    r = None if log is None or len(log) > MAX_STORED_LOG else levels.replay(index, t.seed, log)
    if r is None:
        return refused(s, username, index, "That run could not be replayed")
    if not r.complete:
        attempt(s, username, index, t.seed, log, r, clock.now())
        return refused(s, username, index, "That run does not reach the exit")
    if r.ticks != ticks or r.hash != hash_value:
        return refused(s, username, index, "That run does not replay to the result it claims")
    elapsed = (clock.now() - issued) // 1000 + 5
    seconds = r.ticks // levels.TICKS_PER_SECOND
    if seconds > elapsed:
        return refused(s, username, index,
                       "That run lasts %d seconds, but it started %d seconds ago" % (seconds, elapsed))
    return record(s, username, index, bool(t.daily), t.seed, log, r, clock.now())


def attempt(s, username, index, seed, log, result, when):
    """Keeps an unfinished run that died, for the admin heatmap; a few an
    hour per player and level."""
    if result is None or result.deaths == 0:
        return
    level = levels.IDS[index]
    recent = s.scalar(select(func.count()).select_from(Attempt).where(
        Attempt.username == username, Attempt.level == level, Attempt.created_at >= when - 3600000))
    if recent >= ATTEMPTS_PER_HOUR:
        return
    s.add(Attempt(id=ids.next_id(), username=username, level=level, seed=seed, log=log, created_at=when))


def _result(accepted, flagged, new_best, score, ticks, stars, best, rank, coins, message):
    # RunResultDto(accepted, flagged, newBest, score, ticks, stars, best, rank, coinsEarned, message)
    return {"accepted": accepted, "flagged": flagged, "newBest": new_best, "score": score, "ticks": ticks,
            "stars": stars, "best": best, "rank": rank, "coinsEarned": coins, "message": message}


def refused(s, username, index, message):
    return _result(False, False, False, 0, 0, 0, best(s, username, index), 0, 0, message)


def record(s, username, index, daily, seed, log, result, when):
    """Stores an accepted run and pays for it: coins for a new best or the
    day's first daily, stars into the progress, a flag when too fast."""
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    level = levels.IDS[index]
    score = levels.points(index, result)
    stars = levels.stars(index, result)
    before = best(s, username, index)
    day = clock.day_of(when)
    r = ScoreRun(id=ids.next_id(), username=username, level=level, daily=1 if daily else 0, score=score,
                 ticks=result.ticks, stars=stars, seed=seed, log=log, day=day, created_at=when, struck=0)
    first_daily = daily and s.scalar(select(func.count()).select_from(ScoreRun).where(
        ScoreRun.username == username, ScoreRun.daily == 1, ScoreRun.day == day)) == 0
    s.add(r)
    new_best = not daily and score > before
    coins = (min(MAX_COINS, max(0, result.coins)) if new_best or first_daily else 0) \
        + (DAILY_BONUS if first_daily else 0)
    p.coins = p.coins + coins
    p.progress = progress.raise_to(p.progress, index, stars)
    if daily and score > p.best_daily:
        p.best_daily = score
    p.runs = p.runs + 1
    p.last_seen = max(when, p.last_seen)
    flagged = result.ticks < floor(index)
    if flagged:
        p.flagged = 1
    s.flush()
    if flagged:
        flags.file(s, p, r, "Faster than the solver")
    return _result(True, flagged, new_best, score, result.ticks, stars,
                   p.best_daily if daily else max(before, score),
                   0 if daily else boards.rank(s, username, level), coins, "New best!" if new_best else "Run saved")


def floor(index):
    """The fewest ticks an honest run of a level takes: FLOOR_RATIO of the
    recorded solution's."""
    if _floors[0] is None:
        f = []
        for i in range(len(levels.IDS)):
            demo = levels.demo(i)
            r = None if len(demo) == 0 else levels.replay(i, 1, demo)
            f.append(0 if r is None or not r.complete else int(r.ticks * FLOOR_RATIO))
        _floors[0] = f
    return _floors[0][index]


def recompute_bests(s, username):
    """Rebuilds a player's stars and best daily from the runs still standing."""
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    prog = progress.EMPTY
    best_daily = 0
    for r in s.scalars(select(ScoreRun).where(ScoreRun.username == username, ScoreRun.struck == 0)
                       .order_by(ScoreRun.created_at.asc(), ScoreRun.id.asc())).all():
        prog = progress.raise_to(prog, levels.index_of(r.level), r.stars)
        if r.daily:
            best_daily = max(best_daily, r.score)
    p.progress = prog
    p.best_daily = best_daily


def sweep(s):
    """Drops tickets expired a day ago and attempts past ATTEMPT_DAYS."""
    s.execute(delete(RunTicket).where(RunTicket.expires_at < clock.now() - clock.DAY))
    s.execute(delete(Attempt).where(Attempt.created_at < clock.now() - ATTEMPT_DAYS * clock.DAY))


def best(s, username, index):
    if index < 0:
        return 0
    r = boards.best_of(s, username, levels.IDS[index])
    return 0 if r is None else r.score
