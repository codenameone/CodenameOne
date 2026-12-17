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
"""``Runs``: tickets, and judging the sessions played on them.

A session is played on the phone against bots, so what the server checks is
that its claim is possible (``ScoreBounds``, the template's shared rules)
and no longer than the time since its ticket was issued. A possible but
improbable one is kept and flagged for an admin. A royale is dealt here,
so it is recorded with nothing to check (``record_royale``).
"""
import secrets

from sqlalchemy import delete, func, select, update

from tells import clock, ids, rules
from tells.admin import flags
from tells.domain import Profile, RunTicket, ScoreRun
from tells.run import boards, daily_seeds, modes
from tells.web import Status

TICKET_MILLIS = 2 * 60 * 60 * 1000
MAX_COINS = 120
DAILY_BONUS = 5


def start(s, username, mode):
    """``POST /api/runs/start``: a RunTicketDto."""
    m = modes.playable(mode)
    now = clock.now()
    t = RunTicket(token=ids.next_id(), username=username, mode=m,
                  seed=daily_seeds.seed_of(s, now) if m == modes.DAILY else _random_seed(),
                  expires_at=now + TICKET_MILLIS, used=0)
    s.add(t)
    # RunTicketDto(token, mode, seed, expiresAt)
    return {"token": t.token, "mode": m, "seed": t.seed, "expiresAt": t.expires_at}


def _random_seed():
    # Eight random bytes as a Java long: any of the 2^64, signed.
    v = secrets.randbits(64)
    return v - (1 << 64) if v >= 1 << 63 else v


def _result(accepted, flagged, new_best, best_value, rank, coins, message):
    # RunResultDto(accepted, flagged, newBest, best, rank, coinsEarned, message)
    return {"accepted": accepted, "flagged": flagged, "newBest": new_best, "best": best_value,
            "rank": rank, "coinsEarned": coins, "message": message}


def submit(s, username, run):
    """``POST /api/runs``: a RunResultDto. A refusal the player can do
    nothing about (a stale or reused ticket) is a 4xx; a run past
    ScoreBounds is answered accepted=false with the reason, which the app
    shows."""
    if run is None or run.get("token") is None:
        raise Status(400, "No run")
    t = s.get(RunTicket, run["token"])
    if t is None or t.username != username:
        raise Status(404, "Unknown ticket")
    if t.used:
        raise Status(409, "That ticket was already used")
    if t.expires_at < clock.now():
        raise Status(410, "That ticket has expired")
    claimed = run.get("mode")
    if claimed is None or t.mode.lower() != claimed.lower():
        raise Status(400, "That ticket is for " + t.mode)
    # Spent before anything else, and by a conditional update, so a second
    # submit racing this one finds it used even before this commits.
    if s.execute(update(RunTicket).where(RunTicket.token == t.token, RunTicket.used == 0)
                 .values(used=1)).rowcount == 0:
        raise Status(409, "That ticket was already used")
    s.expire(t)
    # The run cannot have lasted longer than the ticket has existed: the
    # seconds the client claims are what every bound below scales with.
    issued = t.expires_at - TICKET_MILLIS
    elapsed = _java_div(clock.now() - issued, 1000) + 5
    score, hands, wins, seconds, face = run["score"], run["hands"], run["wins"], run["seconds"], run["faceScore"]
    if seconds > elapsed:
        return _result(False, False, False, best(profile(s, username), t.mode), 0, 0,
                       "That run claims %d seconds, but it started %d seconds ago" % (seconds, elapsed))
    if not rules.possible(score, hands, wins, seconds) or face < 0 or face > rules.MAX_FACE_SCORE:
        return _result(False, False, False, best(profile(s, username), t.mode), 0, 0,
                       "Ending with %d chips after %d hands in %d seconds is not possible"
                       % (score, hands, seconds))
    return accept(s, username, t.mode, run, clock.now())


def _java_div(a, b):
    """Java's long division, which truncates toward zero."""
    q = abs(a) // abs(b)
    return q if (a >= 0) == (b >= 0) else -q


def _hold(s, username):
    """``ProfileRepository.hold``: a no-op update that takes the profile's
    row lock, so concurrent payouts to one player queue up."""
    return s.execute(update(Profile).where(Profile.username == username)
                     .values(created_at=Profile.created_at)).rowcount


def accept(s, username, mode, run, when):
    """Stores an accepted run and pays for it. Also how the demo data is
    written, with a ``when`` in the past."""
    if _hold(s, username) == 0:
        raise Status(404, "No such account")
    p = profile(s, username)
    score = run["score"]
    r = ScoreRun(id=ids.next_id(), username=username, mode=mode, score=score, hands=run["hands"],
                 wins=run["wins"], seconds=run["seconds"], face_score=run["faceScore"],
                 day=clock.day_of(when), created_at=when, struck=0)
    s.add(r)
    before = best(p, mode)
    new_best = score > before
    if new_best:
        _set_best(p, mode, score)
    coins = int(min(MAX_COINS, _java_div(score, 50))) + (DAILY_BONUS if mode == modes.DAILY else 0)
    p.coins = p.coins + coins
    p.runs = p.runs + 1
    p.last_seen = max(when, p.last_seen)
    flagged = rules.suspicious(score, run["seconds"])
    if flagged:
        p.flagged = 1
    s.flush()
    if flagged:
        flags.file(s, p, r, "Took %d chips in under %d seconds" % (score, rules.SUSPICIOUS_SECONDS))
        s.flush()
    return _result(True, flagged, new_best, max(before, score), boards.rank(s, username, mode), coins,
                   "New best!" if new_best else "Run saved")


def record_royale(s, username, place, field, hands, seconds):
    """Records a finished royale for a person and pays its prize: the server
    dealt every hand, so there is nothing to check. The score on the board
    is how many players they outlasted. Answers the coins paid."""
    if _hold(s, username) == 0:
        raise Status(404, "No such account")
    when = clock.now()
    p = profile(s, username)
    outlasted = max(0, field - place)
    s.add(ScoreRun(id=ids.next_id(), username=username, mode=modes.ROYALE, score=outlasted, hands=hands,
                   wins=1 if place == 1 else 0, seconds=max(1, seconds), face_score=0,
                   day=clock.day_of(when), created_at=when, struck=0))
    if outlasted > p.best_royale:
        p.best_royale = outlasted
    coins = royale_prize(place, field)
    p.coins = p.coins + coins
    p.runs = p.runs + 1
    p.last_seen = when
    s.flush()
    return coins


def royale_prize(place, field):
    """The winner takes the most, the podium does well, and everyone gets
    something per player outlasted."""
    base = 10 + 5 * max(0, field - place)
    if place == 1:
        return base + 400
    if place <= 3:
        return base + 120
    return base


def recompute_bests(s, username):
    """Works a player's bests out again from their standing runs, after an
    admin struck some."""
    p = profile(s, username)
    p.best_solo = 0
    p.best_trainer = 0
    p.best_daily = 0
    p.best_royale = 0
    s.flush()
    # One row per mode: the database takes the max, not every run.
    for mode, score, _wins in s.execute(
            select(ScoreRun.mode, func.max(ScoreRun.score), func.max(ScoreRun.wins))
            .where(ScoreRun.username == username, ScoreRun.struck == 0).group_by(ScoreRun.mode)).all():
        value = int(score) if score is not None else 0
        if value > best(p, mode):
            _set_best(p, mode, value)


def sweep(s):
    """Clears the tickets nobody came back for."""
    s.execute(delete(RunTicket).where(RunTicket.expires_at < clock.now() - clock.DAY))


def best(p, mode):
    if mode == modes.SOLO:
        return p.best_solo
    if mode == modes.TRAINER:
        return p.best_trainer
    if mode == modes.ROYALE:
        return p.best_royale
    return p.best_daily


def _set_best(p, mode, score):
    if mode == modes.SOLO:
        p.best_solo = score
    elif mode == modes.TRAINER:
        p.best_trainer = score
    elif mode == modes.ROYALE:
        p.best_royale = score
    else:
        p.best_daily = score


def profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p
