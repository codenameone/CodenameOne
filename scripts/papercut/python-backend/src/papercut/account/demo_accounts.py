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
with, so every screen has something on it. The password of each is
``papercut-demo``.

On any other profile only an admin is created, from ``papercut.admin.email``
and ``papercut.admin.password`` when both are set.
"""
from papercut import clock, config
from papercut.account import accounts
from papercut.friends import friends
from papercut.run import modes, runs

PLAYER = "player@papercut.example"
RIVAL = "rival@papercut.example"
TROUBLE = "trouble@papercut.example"
ADMIN = "admin@papercut.example"
PASSWORD = "papercut-demo"

FIELD = ["Snips", "Dog Ear", "Crease", "Paper Tiger", "Staple", "Quire", "Foolscap", "Vellum",
         "Deckle", "Ream Queen", "Tissue", "Cardstock", "Onion Skin", "Letterhead", "Watermark"]

HOUR = 60 * 60 * 1000
MASK = (1 << 64) - 1


def seed(s):
    if not config.is_development():
        email = config.get("papercut.admin.email", "")
        password = config.get("papercut.admin.password", "")
        if len(email) > 0 and len(password) >= 8 and not accounts.exists(s, accounts.email(email)):
            accounts.create(s, accounts.email(email), password, "Administrator", True)
        return
    if accounts.exists(s, PLAYER):
        # Seeded on an earlier start against a database that kept it.
        return
    now = clock.now()
    accounts.create(s, PLAYER, PASSWORD, "Riley", False)
    accounts.create(s, RIVAL, PASSWORD, "Morgan", False)
    accounts.create(s, ADMIN, PASSWORD, "Editor in Chief", True)
    accounts.create(s, TROUBLE, PASSWORD, "Too Sharp", False)
    s.flush()
    run(s, PLAYER, modes.CLASSIC, 182000, 240, now - 3 * clock.DAY)
    run(s, PLAYER, modes.FOLD, 96000, 150, now - clock.DAY)
    run(s, RIVAL, modes.CLASSIC, 214000, 260, today(now, 2 * HOUR))
    run(s, RIVAL, modes.DAILY, 121000, 190, today(now, HOUR))
    # Ten thousand points a second: possible, so kept, but past the
    # suspicious line, so it waits in the console's flag queue.
    runs.accept(s, TROUBLE, modes.CLASSIC, dto(modes.CLASSIC, 600000, 200, 0, 60, 20), today(now, 30 * 60 * 1000))
    # Java's long LCG; the state is kept unsigned, which is what >>> reads.
    state = 20261120
    for i, name in enumerate(FIELD):
        who = "rival%d@papercut.example" % (i + 1)
        accounts.create(s, who, PASSWORD, name, False)
        s.flush()
        for mode in (modes.CLASSIC, modes.FOLD, modes.DAILY):
            # An old run, one this week and, for most, one today.
            ages = (20 * clock.DAY, 2 * clock.DAY, HOUR)
            for a, age in enumerate(ages):
                state = (state * 6364136223846793005 + 1442695040888963407) & MASK
                if a == 2 and ((state >> 33) % 4) == 0:
                    continue
                seconds = 90 + (state >> 20) % 420
                score = seconds * (400 + (state >> 40) % 1800)
                ago = age + (state >> 45) % 3600000
                run(s, who, mode, score, seconds, today(now, ago) if a == 2 else now - ago)
    friends.add(s, PLAYER, RIVAL)
    friends.add(s, PLAYER, "rival1@papercut.example")
    friends.add(s, PLAYER, "rival2@papercut.example")


def today(now, ago):
    """``ago`` before ``now``, but never before the day ``now`` is in. A run
    meant for today's boards that lands on yesterday leaves them empty --
    every start in the first two hours of a UTC day did."""
    return max(clock.day_of(now), now - ago)


def dto(mode, score, kills, gates, seconds, multiplier):
    # RunDto(token, mode, score, kills, gates, seconds, peakMultiplier)
    return {"token": None, "mode": mode, "score": score, "kills": kills, "gates": gates, "seconds": seconds,
            "peakMultiplier": multiplier}


def run(s, who, mode, score, seconds, when):
    """A believable run: enough cuts for the score, well inside the bounds."""
    kills = score // 2000 + 10
    gates = max(1, seconds // 12) if mode == modes.FOLD else 0
    multiplier = min(20, 2 + score // 25000)
    runs.accept(s, who, mode, dto(mode, score, kills, gates, seconds, multiplier), when)
