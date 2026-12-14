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
"""``DemoAccounts``: the accounts a development server starts with -- two
players to challenge each other, one flagged player for the console to find,
and an admin. The password of each is ``dash-demo``.

Anywhere else only the admin is made, and only when ``dash.admin.email`` and
``dash.admin.password`` say who.

The field of runners on the boards, the spotlight and the two pipelines
are here (slice b). What is added by the slice that ports what it seeds
with (SLICES.md): the races of the month of
history behind the field (``DemoHistory``, d).
"""
from dash import config, rules
from dash.account import accounts, demo_history
from dash.admin import flags
from dash.forge import scores
from dash.progress import progression
from dash.social import pipelines, promotion

PLAYER = "player@dash.example"
RIVAL = "rival@dash.example"
TROUBLE = "trouble@dash.example"
ADMIN = "admin@dash.example"
PASSWORD = "dash-demo"

# Runners already on the boards when a development server starts: e-mail,
# name and the bot's skill. Slice (b) posts their runs.
FIELD = [
    ["nova@dash.example", "Nova", "97"],
    ["kai@dash.example", "Kai", "64"],
    ["juno@dash.example", "Juno", "46"],
    ["ezra@dash.example", "Ezra", "40"],
    ["sasha@dash.example", "Sasha", "34"],
    ["dev@dash.example", "Dev", "28"],
    ["ivy@dash.example", "Ivy", "22"],
    ["theo@dash.example", "Theo", "16"],
]


def seed(s):
    if not config.is_development():
        email = config.get("dash.admin.email", "")
        password = config.get("dash.admin.password", "")
        if len(email) > 0 and len(password) >= 8 and not accounts.exists(s, accounts.email(email)):
            accounts.create(s, accounts.email(email), password, "Administrator", True)
        return
    _add(s, PLAYER, "Riley", False)
    _add(s, RIVAL, "Morgan", False)
    _add(s, ADMIN, "Game Master", True)
    _field(s)
    if not accounts.exists(s, TROUBLE):
        _add(s, TROUBLE, "Sore Loser", False)
        flags.auto(s, TROUBLE, "Left three races in a row", None)
    # A banner on the home screen from the start, so the spotlight the
    # console's Promote tab sets is there to be seen and changed.
    banner = promotion.spotlight(s)["text"]
    if banner is None or len(banner) == 0:
        promotion.set_spotlight(s, ADMIN, {"text": "New: build your own levels in the Forge and share them",
                                           "packId": "", "screen": "forge"})
    # Two pipelines to start from: one brings lapsed players back, the
    # other (off until someone turns it on) rewards a keen player who has
    # never bought anything.
    if not pipelines.listing(s):
        pipelines.save(s, ADMIN, {"name": "Win back", "enabled": True,
                                  "conditions": [{"field": "daysAway", "op": ">=", "value": 7},
                                                 {"field": "races", "op": ">=", "value": 1}],
                                  "action": pipelines.PUSH, "title": "Your runner misses you",
                                  "body": "A new track is live. Come back for a race!", "screen": "race",
                                  "amount": 0, "cooldownDays": 14})
        pipelines.save(s, ADMIN, {"name": "Keen, never paid", "enabled": False,
                                  "conditions": [{"field": "races", "op": ">=", "value": 10},
                                                 {"field": "purchases", "op": "=", "value": 0}],
                                  "action": pipelines.GEMS, "title": "A gift for you",
                                  "body": "20 gems for your next crate. Thanks for playing!", "screen": "shop",
                                  "amount": 20, "cooldownDays": 30})


def _field(s):
    """Runners already on the boards, so a leaderboard has a field to climb
    from the first run. Their runs are the rules' own bot, played on this
    week's seed and submitted like anyone's, so every score is a real,
    verified run."""
    week = scores.today() // 7
    for i, row in enumerate(FIELD):
        who = row[0]
        if accounts.exists(s, who):
            continue
        _add(s, who, row[1], False)
        skill = int(row[2])
        for level in rules.game_levels():
            seed = rules.weekly_seed(week, level.id)
            _post(s, who, level, seed, skill, i)
            if scores.DAILY_LEVEL == level.id:
                _post(s, who, level, rules.daily_seed(scores.today()), skill, i)
    demo_history.seed(s, FIELD)


def _post(s, who, level, seed, skill, salt):
    replay, played = rules.play_bot(level, seed, skill, salt)
    scores.submit(s, who, level.id, replay, played)


def _add(s, username, name, admin):
    if not accounts.exists(s, username):
        accounts.create(s, username, PASSWORD, name, admin)
        progression.seed_demo(s, username)
