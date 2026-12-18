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
"""``DemoAccounts``: the accounts and runs the dev and test profiles start
with: a player, a rival, an admin, and a field of rivals with runs spread
over all three modes, this week and today, so every board and the daily
table have something on them. The password of each is ``tells-demo``.

On any other profile only an admin is created, from ``tells.admin.email``
and ``tells.admin.password`` when both are set.
"""
from tells import clock, config
from tells.account import accounts
from tells.friends import friends
from tells.run import modes, runs

PLAYER = "player@tells.example"
RIVAL = "rival@tells.example"
TROUBLE = "trouble@tells.example"
ADMIN = "admin@tells.example"
PASSWORD = "tells-demo"

FIELD = ["Pocket Rockets", "River Rat", "Gutshot Gus", "Nit Nancy", "Slowplay Sam", "Tilted Tom",
         "Donk Dynasty", "Whale Watcher", "Fish Fry", "Muck Mike", "Kicker Kate", "Ace Ventura",
         "Flop Flipper", "Check Raise Chu", "Rivered Rita"]

MASK = (1 << 64) - 1


def seed(s):
    if not config.is_development():
        email = config.get("tells.admin.email", "")
        password = config.get("tells.admin.password", "")
        if len(email) > 0 and len(password) >= 8 and not accounts.exists(s, accounts.email(email)):
            accounts.create(s, accounts.email(email), password, "Administrator", True)
        return
    if accounts.exists(s, PLAYER):
        # Seeded on an earlier start against a database that kept it.
        return
    now = clock.now()
    accounts.create(s, PLAYER, PASSWORD, "Riley", False)
    accounts.create(s, RIVAL, PASSWORD, "Morgan", False)
    accounts.create(s, ADMIN, PASSWORD, "Pit Boss", True)
    accounts.create(s, TROUBLE, PASSWORD, "Too Sharp", False)
    s.flush()
    _run(s, PLAYER, modes.SOLO, 2400, 900, now - 3 * clock.DAY)
    _run(s, PLAYER, modes.TRAINER, 1600, 600, now - clock.DAY)
    _run(s, RIVAL, modes.SOLO, 2900, 1100, _today(now, 2 * 60 * 60 * 1000))
    _run(s, RIVAL, modes.DAILY, 2100, 700, _today(now, 60 * 60 * 1000))
    # Most of the table in a minute: possible, so kept, but past the
    # suspicious line, so it waits in the console's flag queue.
    runs.accept(s, TROUBLE, modes.SOLO, _dto(modes.SOLO, 4800, 18, 9, 60, 40), _today(now, 30 * 60 * 1000))
    # The Java seeding's long LCG, kept as its unsigned 64 bits, so its
    # unsigned shifts are plain shifts here.
    state = 20261120
    ages = [20 * clock.DAY, 2 * clock.DAY, 60 * 60 * 1000]
    for i in range(len(FIELD)):
        who = "rival%d@tells.example" % (i + 1)
        accounts.create(s, who, PASSWORD, FIELD[i], False)
        s.flush()
        for mode in (modes.SOLO, modes.TRAINER, modes.DAILY):
            # An old run, one this week and, for most, one today.
            for a in range(len(ages)):
                state = (state * 6364136223846793005 + 1442695040888963407) & MASK
                if a == 2 and (state >> 33) % 4 == 0:
                    continue
                seconds = 300 + (state >> 20) % 1500
                # Below the demo players' and every test's scores, so a
                # board's top is whoever a test put there.
                score = 200 + (state >> 40) % 1600
                ago = ages[a] + (state >> 45) % 3600000
                _run(s, who, mode, score, seconds, _today(now, ago) if a == 2 else now - ago)
    s.flush()
    friends.add(s, PLAYER, RIVAL)
    friends.add(s, PLAYER, "rival1@tells.example")
    friends.add(s, PLAYER, "rival2@tells.example")


def _today(now, ago):
    """``ago`` before ``now``, but never before the day ``now`` is in: a run
    meant for today's boards that lands on yesterday leaves them empty."""
    return max(clock.day_of(now), now - ago)


def _dto(mode, score, hands, wins, seconds, face):
    return {"token": None, "mode": mode, "score": score, "hands": hands, "wins": wins, "seconds": seconds,
            "faceScore": face}


def _run(s, who, mode, score, seconds, when):
    """A believable session: a hand every ten seconds, a third of them won."""
    hands = max(1, seconds // 10)
    wins = max(1, hands // 3)
    face = 40 + score % 55 if mode == modes.TRAINER else 0
    runs.accept(s, who, mode, _dto(mode, score, hands, wins, seconds, face), when)
    s.flush()
