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
``ledge-demo``.

On any other profile only an admin is created, from ``ledge.admin.email``
and ``ledge.admin.password`` when both are set.
"""
from ledge import clock, config, ids, levels
from ledge.account import accounts
from ledge.admin import flags
from ledge.friends import friends
from ledge.run import runs

PLAYER = "player@ledge.example"
RIVAL = "rival@ledge.example"
TROUBLE = "trouble@ledge.example"
ADMIN = "admin@ledge.example"
PASSWORD = "ledge-demo"

SEED = 1

FIELD = ["Hopper", "Wren", "Cinder", "Moss", "Pip", "Bramble", "Skye", "Flint",
         "Juniper", "Rook", "Tumble", "Sorrel", "Kestrel", "Nettle", "Ash"]


def seed(s):
    if not config.is_development():
        email = config.get("ledge.admin.email", "")
        password = config.get("ledge.admin.password", "")
        if len(email) > 0 and len(password) >= 8 and not accounts.exists(s, accounts.email(email)):
            accounts.create(s, accounts.email(email), password, "Administrator", True)
        return
    if accounts.exists(s, PLAYER):
        return
    now = clock.now()
    accounts.create(s, PLAYER, PASSWORD, "Riley", False)
    accounts.create(s, RIVAL, PASSWORD, "Morgan", False)
    accounts.create(s, ADMIN, PASSWORD, "Editor in Chief", True)
    accounts.create(s, TROUBLE, PASSWORD, "Too Sharp", False)
    s.flush()
    solved = []
    for i in range(len(levels.IDS)):
        demo = levels.demo(i)
        r = None if len(demo) == 0 else levels.replay(i, SEED, demo)
        solved.append(r if r is not None and r.complete else None)
    _clear(s, solved, PLAYER, 5, now - 3 * clock.DAY)
    accounts.grant(s, PLAYER, 300)
    _clear(s, solved, RIVAL, 7, now - 2 * 60 * 60 * 1000)
    _clear(s, solved, TROUBLE, 2, now - 30 * 60 * 1000)
    s.flush()
    flags.report(s, TROUBLE, "Reported by other players")
    ages = [20 * clock.DAY, 2 * clock.DAY, 60 * 60 * 1000]
    for i in range(len(FIELD)):
        who = "rival%d@ledge.example" % (i + 1)
        accounts.create(s, who, PASSWORD, FIELD[i], False)
        s.flush()
        _clear(s, solved, who, 1 + i % len(solved), now - ages[i % len(ages)] - i * 60000)
    _attempts(s, solved, now)
    s.flush()
    friends.add(s, PLAYER, RIVAL)
    friends.add(s, PLAYER, "rival1@ledge.example")
    friends.add(s, PLAYER, "rival2@ledge.example")


def _clear(s, solved, who, count, when):
    """Clears a player's first ``count`` levels with the recorded routes,
    each with a pause in it so no two players' runs tie."""
    for i in range(min(count, len(solved))):
        if solved[i] is None:
            continue
        wait = 15 + ((ids.java_hash(who) ^ (i * 7919)) & 0x7fffffff) % 136
        encoded = levels.demo(i)
        route = levels.decode(encoded, levels.MAX_TICKS)
        r = solved[i]
        at = len(route) - 10
        while at > 0 and len(route) - at < 1200:
            log = levels.encode(route[:at] + [0] * wait + route[at:])
            paused = levels.replay(i, SEED, log)
            if paused is not None and paused.complete:
                encoded = log
                r = paused
                break
            at -= 20
        runs.record(s, who, i, False, SEED, encoded, r, when + i * 1000)
        s.flush()


def _attempts(s, solved, now):
    """Runs that died, for the admin heatmap."""
    for i in range(min(5, len(solved))):
        demo = levels.demo(i)
        if solved[i] is None or len(demo) == 0:
            continue
        route = levels.decode(demo, levels.MAX_TICKS)
        tail = [levels.RIGHT | (levels.JUMP if t % 40 < 12 else 0) for t in range(1800)]
        for k in range(1, 13):
            follow = len(route) * k // 14
            encoded = levels.encode(route[:follow] + tail)
            r = levels.replay(i, SEED, encoded)
            if r is not None and not r.complete:
                runs.attempt(s, "demo-%d" % k, i, SEED, encoded, r, now - k * 60000)
                s.flush()
