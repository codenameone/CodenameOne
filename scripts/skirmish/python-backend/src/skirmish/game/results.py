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
"""``Results``: records a finished match: the replay, and what it did to each
player."""
from skirmish import clock, db, rules
from skirmish.admin import flags
from skirmish.domain import MatchRecord, Profile
from skirmish.progress import progression
from skirmish.social import referrals

WIN_TROPHIES = 30
LOSS_TROPHIES = 20
WIN_COINS = 20
BOT_WIN_COINS = 5
# Matches left early in a row before the server flags a player.
QUITTER_STREAK = 3


class Outcome:
    """What one side got out of a match."""

    def __init__(self, trophies, coins):
        self.trophies = trophies
        self.coins = coins


def record(room):
    """The match and each player's result, in one transaction."""
    s = db.session()
    try:
        out = _save(s, room)
        quitter = room.seats[room.forfeit] if room.forfeit >= 0 else None
        if quitter is not None and not quitter.is_bot():
            p = s.get(Profile, quitter.username)
            if p is not None and p.left_streak == QUITTER_STREAK:
                flags.auto(s, quitter.username, "Left %d matches in a row" % QUITTER_STREAK, room.id)
        # After every profile is saved: paying an inviter writes a profile,
        # and that inviter may be the other seat of this very match.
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
    result = room.result()
    bot = room.seats[1].is_bot()
    replay = room.replay()
    cards = [0, 0]
    spells = [0, 0]
    for i in range(int(room.log.size())):
        c = room.log.get(i)
        player = int(c.player)
        cards[player] += 1
        if rules.is_spell(str(c.cardId)):
            spells[player] += 1
    now = clock.wall()
    out = [None, None]
    for i in range(2):
        seat = room.seats[i]
        if seat.is_bot():
            out[i] = Outcome(0, 0)
            continue
        p = s.get(Profile, seat.username)
        if p is None:
            out[i] = Outcome(0, 0)
            continue
        trophies = 0
        coins = 0
        if result == i:
            trophies = 0 if bot else WIN_TROPHIES
            coins = BOT_WIN_COINS if bot else WIN_COINS
            p.wins = p.wins + 1
        elif result == rules.DRAW:
            p.draws = p.draws + 1
        else:
            trophies = 0 if bot else -min(LOSS_TROPHIES, p.trophies)
            p.losses = p.losses + 1
        p.trophies = p.trophies + trophies
        p.coins = p.coins + coins
        p.left_streak = p.left_streak + 1 if room.forfeit == i else 0
        p.last_seen = now
        progression.after_match(s, p, result == i, result == rules.DRAW, room.match.crowns(i), cards[i], spells[i])
        out[i] = Outcome(trophies, coins)
    s.add(MatchRecord(id=room.id, player0=room.seats[0].username, player1=room.seats[1].username,
                      name0=room.seats[0].name, name1=room.seats[1].name, result=result,
                      crowns0=room.match.crowns(0), crowns1=room.match.crowns(1), trophies0=out[0].trophies,
                      trophies1=out[1].trophies, ticks=room.match.tick(), ended_at=now,
                      rules_version=rules.RULES_VERSION, replay=replay))
    s.flush()
    return out
