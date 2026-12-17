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

"""``DemoAccounts``: the accounts a development server starts with, and the
administrator a production one is given by its configuration."""
import time

from parley import clock, config
from parley.account import accounts, moderation
from parley.chat import conversations
from parley.contact import contacts
from parley.domain import Profile

ALICE = "alice@parley.example"
BOB = "bob@parley.example"
CAROL = "carol@parley.example"
DAN = "dan@parley.example"
ADMIN = "admin@parley.example"
BOT = conversations.BOT
FLAGGED = "mallory@parley.example"
PASSWORD = "parley-demo"
DAY = 86400000


def seed(s):
    admin_email = config.get("parley.admin.email", "")
    admin_password = config.get("parley.admin.password", "")
    if not config.is_development():
        if len(admin_email) > 0 and len(admin_password) >= 8:
            _add(s, accounts.email(admin_email), admin_password, "Administrator", "+10000000", "", True)
        return
    first = not accounts.exists(s, FLAGGED)
    _add(s, ALICE, PASSWORD, "Alice Avery", "+15550100", "Hiking whenever it is not raining", False)
    _add(s, BOB, PASSWORD, "Bob Brennan", "+15550101", "At the climbing gym", False)
    _add(s, CAROL, PASSWORD, "Carol Chen", "+15550102", "Available", False)
    _add(s, DAN, PASSWORD, "Dan Dorsey", "+15550103", "Do not disturb", False)
    _add(s, ADMIN, PASSWORD, "Alex Admin", "+15550104", "Running Parley", True)
    _add(s, BOT, PASSWORD + "-bot-" + str(time.perf_counter_ns()), "Parley Bot", "+15550199",
         "A demo bot. Not end-to-end encrypted.", False)
    _add(s, FLAGGED, PASSWORD, "Mallory Mason", "+15550105", "", False)
    if first:
        _conversations(s)
        _flag(s, FLAGGED, "Sent the same link to every group", 2)
        contacts.report(s, CAROL, {"username": FLAGGED, "conversationId": "",
                                   "reason": "Spam in the hiking group",
                                   "evidence": '"Win a free phone: tap here" -- sent three times in an hour'})
        s.commit()


def _conversations(s):
    hike = conversations.create(s, ALICE, {"kind": conversations.GROUP, "title": "Weekend hike",
                                           "members": [BOB, CAROL, DAN]})
    conversations.edit(s, ALICE, hike["id"], {"title": "Weekend hike", "about": "Saturday, 8am at the trailhead",
                                              "disappearingSeconds": 0, "adminsOnly": False})
    s.commit()
    family = conversations.create(s, BOB, {"kind": conversations.GROUP, "title": "Brennan family",
                                           "members": [ALICE, CAROL]})
    conversations.edit(s, BOB, family["id"], {"title": "Brennan family", "about": "", "disappearingSeconds": 86400,
                                              "adminsOnly": False})
    s.commit()
    conversations.create(s, ADMIN, {"kind": conversations.CHANNEL, "title": "Parley news",
                                    "members": [ALICE, BOB, CAROL, DAN]})
    s.commit()
    conversations.create(s, ALICE, {"kind": conversations.DIRECT, "title": "", "members": [BOT]})
    s.commit()


def _flag(s, username, why, days_ago):
    profile = s.get(Profile, username)
    profile.flagged = 1
    profile.flag_reason = why
    moderation.record(s, username, ADMIN, moderation.FLAG, why, clock.wall() - days_ago * DAY)
    s.commit()


def _add(s, username, password, name, phone, about, admin):
    if accounts.exists(s, username):
        return
    try:
        accounts.create(s, username, password, name, phone, True, admin)
        if len(about) > 0:
            profile = s.get(Profile, username)
            if profile is not None:
                profile.about = about
        s.commit()
    except Exception:
        # Two servers started together against a new database both make the
        # account and the second insert fails on the name; the other's is the
        # one wanted. Any other failure leaves no account and is reported.
        s.rollback()
        if not accounts.exists(s, username):
            raise
