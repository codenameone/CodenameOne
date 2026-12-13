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
"""``Runs``: tickets and results.

The server never plays a run again (see ``bounds``). What it can hold a
result to is that it answers a ticket this server issued, once, for the
mode it was issued for, and that its numbers are arithmetic the game could
have produced. A ticket also pins the daily's seed, so a daily result is
always for the sheet everybody else was dealt.
"""
import secrets

from sqlalchemy import delete, func, select, update

from papercut import bounds, clock, ids
from papercut.admin import flags
from papercut.domain import Profile, RunTicket, ScoreRun
from papercut.run import boards, daily_seeds, modes
from papercut.web import Status

TICKET_MILLIS = 2 * 60 * 60 * 1000
MAX_COINS = 100
DAILY_BONUS = 5


def start(s, username, mode):
    """``POST /api/runs/start``: a RunTicketDto."""
    m = modes.mode(mode)
    now = clock.now()
    t = RunTicket(token=ids.next_id(), username=username, mode=m,
                  seed=daily_seeds.seed_of(s, now) if m == modes.DAILY else _random_seed(),
                  expires_at=now + TICKET_MILLIS, used=0)
    s.add(t)
    # RunTicketDto(token, mode, seed, expiresAt)
    return {"token": t.token, "mode": m, "seed": t.seed, "expiresAt": t.expires_at}


def _random_seed():
    # Eight random bytes read as a Java long: signed.
    seed = secrets.randbits(64)
    return seed - (1 << 64) if seed >= (1 << 63) else seed


def _result(accepted, flagged, new_best, best_score, rank, coins, message):
    # RunResultDto(accepted, flagged, newBest, best, rank, coinsEarned, message)
    return {"accepted": accepted, "flagged": flagged, "newBest": new_best, "best": best_score, "rank": rank,
            "coinsEarned": coins, "message": message}


def submit(s, username, run):
    """``POST /api/runs``. A refusal for a reason the player can do nothing
    about (a stale or reused ticket) is a 4xx; a run past the bounds is
    answered ``accepted=false`` with the reason, because the app shows it."""
    if run is None or run["token"] is None:
        raise Status(400, "No run")
    t = s.get(RunTicket, run["token"])
    if t is None or t.username != username:
        raise Status(404, "Unknown ticket")
    if t.used:
        raise Status(409, "That ticket was already used")
    if t.expires_at < clock.now():
        raise Status(410, "That ticket has expired")
    if run["mode"] is None or t.mode.lower() != run["mode"].lower():
        raise Status(400, "That ticket is for " + t.mode)
    # Spent before anything else, and by a conditional update, so a second
    # submit racing this one finds it used even before this commits.
    if s.execute(update(RunTicket).where(RunTicket.token == t.token, RunTicket.used == 0)
                 .values(used=1)).rowcount == 0:
        raise Status(409, "That ticket was already used")
    # The run cannot have lasted longer than the ticket has existed: the
    # seconds the client claims are what every bound below scales with.
    issued = t.expires_at - TICKET_MILLIS
    elapsed = (clock.now() - issued) // 1000 + 5
    if run["seconds"] > elapsed:
        return _result(False, False, False, best(profile(s, username), t.mode), 0, 0,
                       "That run claims %d seconds, but it started %d seconds ago" % (run["seconds"], elapsed))
    cuts = max(0, run["kills"]) + max(0, run["gates"])
    if not bounds.possible(run["score"], cuts, run["seconds"]) or run["peakMultiplier"] > bounds.MAX_MULTIPLIER:
        return _result(False, False, False, best(profile(s, username), t.mode), 0, 0,
                       "That score is not possible in %d seconds with %d cuts" % (run["seconds"], cuts))
    return accept(s, username, t.mode, run, clock.now())


def accept(s, username, mode, run, when):
    """Stores an accepted run and pays for it. Also how the demo data is
    written, with a ``when`` in the past."""
    p = profile(s, username)
    r = ScoreRun(id=ids.next_id(), username=username, mode=mode, score=run["score"], kills=run["kills"],
                 gates=run["gates"], seconds=run["seconds"], peak_multiplier=run["peakMultiplier"],
                 day=clock.day_of(when), created_at=when, struck=0)
    s.add(r)
    before = best(p, mode)
    new_best = run["score"] > before
    if new_best:
        set_best(p, mode, run["score"])
    # A score that reaches here is not negative, so // is Java's division.
    coins = min(MAX_COINS, run["score"] // 1000) + (DAILY_BONUS if mode == modes.DAILY else 0)
    p.ink_coins = p.ink_coins + coins
    p.runs = p.runs + 1
    p.last_seen = max(when, p.last_seen)
    flagged = bounds.suspicious(run["score"], run["seconds"])
    if flagged:
        p.flagged = 1
    s.flush()
    if flagged:
        flags.file(s, p, r, "More than %d points a second" % bounds.SUSPICIOUS_PER_SECOND)
    return _result(True, flagged, new_best, max(before, run["score"]), boards.rank(s, username, mode), coins,
                   "New best!" if new_best else "Run saved")


def recompute_bests(s, username):
    """Works a player's three bests out again from their standing runs,
    after an admin struck some."""
    p = profile(s, username)
    p.best_classic = 0
    p.best_fold = 0
    p.best_daily = 0
    # One row per mode: the database takes the max, not every run.
    for mode, score in s.execute(select(ScoreRun.mode, func.max(ScoreRun.score))
                                 .where(ScoreRun.username == username, ScoreRun.struck == 0)
                                 .group_by(ScoreRun.mode)).all():
        score = 0 if score is None else int(score)
        if score > best(p, mode):
            set_best(p, mode, score)


def sweep(s):
    """Clears the tickets nobody came back for."""
    s.execute(delete(RunTicket).where(RunTicket.expires_at < clock.now() - clock.DAY))


def best(p, mode):
    return p.best_classic if mode == modes.CLASSIC else p.best_fold if mode == modes.FOLD else p.best_daily


def set_best(p, mode, score):
    if mode == modes.CLASSIC:
        p.best_classic = score
    elif mode == modes.FOLD:
        p.best_fold = score
    else:
        p.best_daily = score


def profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p
