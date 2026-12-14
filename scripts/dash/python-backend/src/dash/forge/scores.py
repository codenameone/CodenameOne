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
"""``Scores``: level leaderboards. Every score is a replay the server played
again (``forge.result``), so a number can never be typed in.

The ``all`` board takes any seed: a player could search seeds offline for a
kind track, which is why the timed boards exist. ``week`` and ``day`` count
a run only on that board's seed, the same track for everyone.
"""
from sqlalchemy import func, select

from dash import clock, rules
from dash.domain import CrewMember, Profile, Score
from dash.push import game_pushes
from dash.social import crews, referrals

ALL = "all"
WEEK = "week"
DAY = "day"
FRIENDS = "friends"
CREW = "crew:"
# The daily challenge is always this level, on the day's seed.
DAILY_LEVEL = rules.ENDLESS
# The seed the tutorial and the guest run always play.
FIXED_SEED = 1
# What ``_enter`` answers when the run is no better than the player's best
# on that board.
NOT_BETTER = -2
# The most friends one improved score is pushed to.
MAX_BEATEN_PUSHES = 20


def today():
    """Days since the epoch, UTC: the day number the app counts in too
    (``LevelsForm.week``), so both derive the same weekly seed. Not
    ``clock.day_of``, which answers the day's first millisecond."""
    return clock.now() // clock.DAY


def week_board():
    return "w%d" % (today() // 7)


def day_board():
    return "d%d" % today()


def daily():
    """``DailyDto``."""
    nxt = (today() + 1) * clock.DAY
    return {"day": today(), "level": DAILY_LEVEL, "seed": str(rules.daily_seed(today())),
            "secondsLeft": (nxt - clock.now()) // 1000}


def submit(s, username, level, replay, played):
    """Enters a verified run on every board it qualifies for, and answers
    the run's rank on ``all`` (1 is first)."""
    p = s.get(Profile, username)
    if p is None or p.banned != 0:
        return 0
    if _fair_seed(level, replay.seed, played.content_hash):
        before = _enter(s, ALL, level, p, replay, played)
        if before != NOT_BETTER:
            _tell_friends_beaten(s, p, level, before, played.score)
    if replay.seed == rules.weekly_seed(today() // 7, level):
        _enter(s, week_board(), level, p, replay, played)
    if DAILY_LEVEL == level and replay.seed == rules.daily_seed(today()):
        _enter(s, day_board(), level, p, replay, played)
    above = s.scalar(select(func.count()).select_from(Score)
                     .where(Score.board == ALL, Score.level == level, Score.score > played.score))
    return above + 1


def _fair_seed(level, seed, content_hash):
    """Whether ``seed`` is one the app was handed rather than one it picked.
    The endless stretch of a level is built from the seed, so a board that
    took any seed would let a player search offline for an easy track. The
    app plays this or last week's seed (a run can straddle the change),
    today's or yesterday's daily seed, a pack level's content hash, or the
    fixed seed of the tutorial and the guest run."""
    week = today() // 7
    return (seed == FIXED_SEED or seed == content_hash
            or seed == rules.weekly_seed(week, level) or seed == rules.weekly_seed(week - 1, level)
            or (DAILY_LEVEL == level and (seed == rules.daily_seed(today())
                                          or seed == rules.daily_seed(today() - 1))))


def _tell_friends_beaten(s, p, level, before, score):
    """Friends whose best the new score passed, and that the player's old
    best had not: an improvement that passes nobody new sends nothing."""
    sent = 0
    for f in _friends(s, p.username):
        if sent >= MAX_BEATEN_PUSHES:
            return
        if f == p.username:
            continue
        theirs = s.get(Score, ALL + "|" + level + "|" + f)
        if theirs is not None and theirs.score < score and theirs.score >= before:
            game_pushes.score_beaten(s, f, p.display_name, level, score)
            sent += 1


def _enter(s, board, level, p, replay, played):
    """Answers the player's previous best on the board (-1 when there was
    none), or ``NOT_BETTER`` when the run did not improve on it."""
    id = board + "|" + level + "|" + p.username
    row = s.get(Score, id)
    if row is not None and row.score >= played.score:
        return NOT_BETTER
    before = -1 if row is None else row.score
    if row is None:
        row = Score(id=id, board=board, level=level, username=p.username)
        s.add(row)
    row.display_name = p.display_name
    row.score = played.score
    row.distance = played.distance
    row.coins = played.coins
    row.stars = played.stars
    row.seed = replay.seed
    row.created_at = clock.wall()
    row.replay = replay.encode()
    s.flush()
    return before


def top(s, username, level, board, limit):
    """A board, best first. ``friends`` is the caller, the players they
    invited and everyone in their crews; ``crew:<code>`` is one crew."""
    n = 50 if limit < 1 or limit > 100 else limit
    key = _board_key(board)
    only = None
    if board == FRIENDS:
        only = _friends(s, username)
    elif board is not None and board.startswith(CREW):
        only = set(m.username for m in crews.members_of(s, board[len(CREW):], 100))
    out = []
    rank = 1
    page = 0
    while len(out) < n and page < 20:
        size = n if only is None else 100
        rows = list(s.scalars(select(Score).where(Score.board == key, Score.level == level)
                              .order_by(Score.score.desc(), Score.created_at.asc())
                              .limit(size).offset(page * size)).all())
        for row in rows:
            if only is not None and row.username not in only:
                continue
            if len(out) < n:
                # ScoreDto(rank, displayName, score, distance, coins, stars, replayId)
                out.append({"rank": rank, "displayName": row.display_name, "score": row.score,
                            "distance": row.distance, "coins": row.coins, "stars": row.stars,
                            "replayId": row.id})
            rank += 1
        if only is None or len(rows) < 100:
            break
        page += 1
    return out


def ghost(s, username, level, board):
    """The run just above the caller's best: a ghost close enough to
    chase. None when nobody has run the board."""
    key = _board_key(board)
    mine = s.get(Score, key + "|" + level + "|" + username)
    target = 0 if mine is None else mine.score
    pick = None
    best = None
    # Best first, so the last one above the target is the closest.
    for row in s.scalars(select(Score).where(Score.board == key, Score.level == level)
                         .order_by(Score.score.desc(), Score.created_at.asc()).limit(100)).all():
        if row.username == username:
            continue
        if best is None:
            best = row
        if row.score > target:
            pick = row
    if pick is None:
        pick = best
    if pick is None:
        return None
    # GhostDto(displayName, score, replay)
    return {"displayName": pick.display_name, "score": pick.score, "replay": pick.replay}


def by_id(s, id):
    return s.get(Score, id)


def _board_key(board):
    if board == WEEK:
        return week_board()
    if board == DAY:
        return day_board()
    return ALL


def _friends(s, username):
    out = set()
    out.add(username)
    out.update(referrals.invitees(s, username))
    for mine in crews.crews_of(s, username, 20):
        for m in crews.members_of(s, mine.code, 100):
            out.add(m.username)
    return out
