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
"""``DemoHistory``: a development server's past: what ``demo_accounts``
writes behind its field of runners so the console has a month to chart."""
from sqlalchemy import func, select

from dash import clock, ids, rules
from dash.domain import Profile, RaceRecord, StorePurchase


def seed(s, field):
    """Four weeks behind the field, so the console's charts have a shape on
    a server started this morning: the runners joined on days spread over
    the month, raced each other a few times a day -- real races of the
    rules' bots, replays included -- and now and then bought gems."""
    # Once per database: a first start that died half way through seeds the
    # field again on the next one, but never a second month.
    if s.scalar(select(func.count()).select_from(RaceRecord)) > 0:
        return
    today = clock.day_of(clock.now())
    days = 28
    for i in range(len(field)):
        p = s.get(Profile, field[i][0])
        if p is not None:
            p.created_at = today - (days - 2 - i * 3) * clock.DAY
    s.flush()
    level = rules.game_level(rules.CAUSEWAY)
    for d in range(days - 1, 0, -1):
        day = today - d * clock.DAY
        # Busier as the month goes on and more of the field has joined.
        joined = sum(1 for i in range(len(field)) if days - 2 - i * 3 >= d)
        count = 0 if joined < 2 else 1 + (days - d) // 6 + (d % 3)
        for k in range(count):
            a = (d * 7 + k * 3) % joined
            b = (a + 1 + k) % joined
            if a == b:
                b = (b + 1) % joined
            _race(s, field, level, [a, b], day + (9 + k * 2) * 3600000, d * 131 + k)
        if d % 4 == 1 and joined > 0:
            big = d % 8 == 1
            s.add(StorePurchase(id=ids.next_id(), username=field[d % joined][0], store="demo",
                                sku="dash.gems_500" if big else "dash.gems_80", gems=500 if big else 80,
                                created_at=day + 15 * 3600000))
    s.flush()


def _race(s, field, level, who, ended_at, salt):
    seed = rules.wrap(rules.weekly_seed(ended_at // clock.DAY // 7, level.id) + salt)
    race = rules.play_race(level, seed, [int(field[w][2]) for w in who])
    trophies = []
    for i in range(len(who)):
        place = race.places[i]
        t = 30 if place == 0 else -10
        trophies.append(str(t))
        p = s.get(Profile, field[who[i]][0])
        if p is not None:
            p.trophies = max(0, p.trophies + t)
            if place == 0:
                p.wins = p.wins + 1
            else:
                p.losses = p.losses + 1
            p.last_seen = ended_at
    s.add(RaceRecord(id=ids.next_id(), level=level.id, players=",".join(field[w][0] for w in who),
                     names=",".join(field[w][1] for w in who), places=",".join(str(x) for x in race.places),
                     scores=",".join(str(x) for x in race.points), trophies=",".join(trophies),
                     runners=len(who), humans=len(who), ticks=race.ticks, ended_at=ended_at,
                     rules_version=rules.RULES_VERSION, replay=race.replay))
    s.flush()
