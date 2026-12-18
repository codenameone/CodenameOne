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
and an admin. The password of each is ``skirmish-demo``.

Anywhere else only the admin is made, and only when ``skirmish.admin.email`` and
``skirmish.admin.password`` say who.
"""
from skirmish import config
from skirmish.account import accounts
from skirmish.admin import flags
from skirmish.progress import progression
from skirmish.social import pipelines, promotion

PLAYER = "player@skirmish.example"
RIVAL = "rival@skirmish.example"
TROUBLE = "trouble@skirmish.example"
ADMIN = "admin@skirmish.example"
PASSWORD = "skirmish-demo"


def seed(s):
    if not config.is_development():
        email = config.get("skirmish.admin.email", "")
        password = config.get("skirmish.admin.password", "")
        if len(email) > 0 and len(password) >= 8 and not accounts.exists(s, accounts.email(email)):
            accounts.create(s, accounts.email(email), password, "Administrator", True)
        return
    _add(s, PLAYER, "Riley", False)
    _add(s, RIVAL, "Morgan", False)
    _add(s, ADMIN, "Game Master", True)
    if not accounts.exists(s, TROUBLE):
        _add(s, TROUBLE, "Sore Loser", False)
        flags.auto(s, TROUBLE, "Left three matches in a row", None)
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
                                                 {"field": "battles", "op": ">=", "value": 1}],
                                  "action": pipelines.PUSH, "title": "Your troops miss you",
                                  "body": "A new season has started. Come back for a battle!", "screen": "battle",
                                  "amount": 0, "cooldownDays": 14})
        pipelines.save(s, ADMIN, {"name": "Keen, never paid", "enabled": False,
                                  "conditions": [{"field": "battles", "op": ">=", "value": 10},
                                                 {"field": "purchases", "op": "=", "value": 0}],
                                  "action": pipelines.GEMS, "title": "A gift for you",
                                  "body": "20 gems for your next chest. Thanks for playing!", "screen": "shop",
                                  "amount": 20, "cooldownDays": 30})


def _add(s, username, name, admin):
    if not accounts.exists(s, username):
        accounts.create(s, username, PASSWORD, name, admin)
        progression.seed_demo(s, username)
