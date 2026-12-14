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

What the Java class also seeds is added by the slice that ports what it
seeds with (SLICES.md): the field of runners on the boards and the
spotlight and pipelines (b), the flag on TROUBLE (c), and the month of race
history behind the field (``DemoHistory``, b and d).
"""
from dash import config
from dash.account import accounts
from dash.progress import progression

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
    if not accounts.exists(s, TROUBLE):
        _add(s, TROUBLE, "Sore Loser", False)


def _add(s, username, name, admin):
    if not accounts.exists(s, username):
        accounts.create(s, username, PASSWORD, name, admin)
        progression.seed_demo(s, username)
