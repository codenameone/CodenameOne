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
"""``Results``: records a finished race: the replay, and what it did to each
player."""
from dash import clock, db, rules
from dash.domain import Profile, RaceEntry, RaceRecord
from dash.progress import progression
from dash.social import referrals

# Trophies per place gained or lost: in a race of ``n``, place ``p`` moves
# ``(n - 1 - 2p) * TROPHY_STEP``, so the winner of four gets +30 and the
# last -30, and the sum is zero.
TROPHY_STEP = 10
# Coins are a twentieth of the score, capped.
MAX_RACE_COINS = 50


class Outcome:
    """What one runner got out of a race."""

    def __init__(self, trophies, coins):
        self.trophies = trophies
        self.coins = coins


def trophies(place, runners, humans):
    """The trophy change for ``place`` of ``runners`` with ``humans``
    players in the race. Against bots alone it is halved and never
    negative: losing to the server should not cost a ranking."""
    change = (runners - 1 - 2 * place) * TROPHY_STEP
    if humans <= 1:
        # Java's int division truncates; a negative change is clamped to 0
        # either way.
        change = max(0, int(change / 2))
    return change


def record(room):
    """The race and each player's result, in one transaction."""
    s = db.session()
    try:
        out = _save(s, room)
        # After every profile is saved: paying an inviter writes a profile,
        # and that inviter may be another runner of this very race.
        for seat in room.seats:
            if not seat.is_bot():
                referrals.played(s, seat.username)
        s.commit()
        return out
    except Exception:
        s.rollback()
        raise
    finally:
        s.close()


def _save(s, room):
    n = len(room.seats)
    humans = room.humans()
    places = room.places()
    m = room.match
    out = [None] * n
    now = clock.wall()
    players = []
    names = []
    place_list = []
    score_list = []
    trophy_list = []
    for i in range(n):
        seat = room.seats[i]
        out[i] = Outcome(0, 0)
        if not seat.is_bot():
            p = s.get(Profile, seat.username)
            if p is not None:
                t = trophies(places[i], n, humans)
                t = max(t, -p.trophies)
                coins = 0 if seat.left else min(MAX_RACE_COINS, m.score(i) // 20)
                p.trophies = p.trophies + t
                p.coins = p.coins + coins
                if places[i] == 0:
                    p.wins = p.wins + 1
                else:
                    p.losses = p.losses + 1
                p.left_streak = p.left_streak + 1 if seat.left else 0
                p.last_seen = now
                progression.after_race(s, p, places[i], n, m.z(i) // 1000, m.coins(i))
                out[i] = Outcome(t, coins)
                s.add(RaceEntry(id=room.id + "|" + seat.username, race_id=room.id, username=seat.username,
                                level=room.level, place=places[i], runners=n, score=m.score(i),
                                trophy_change=t, ticks=m.tick(), ended_at=now))
        players.append(seat.username)
        names.append(seat.name.replace(",", " "))
        place_list.append(str(places[i]))
        score_list.append(str(m.score(i)))
        trophy_list.append(str(out[i].trophies))
    s.add(RaceRecord(id=room.id, level=room.level, players=",".join(players), names=",".join(names),
                     places=",".join(place_list), scores=",".join(score_list), trophies=",".join(trophy_list),
                     runners=n, humans=humans, ticks=m.tick(), ended_at=now, rules_version=rules.RULES_VERSION,
                     replay=m.encode()))
    s.flush()
    return out
