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
"""``DemoAccounts``: the accounts a development server starts with."""
from plaza import clock, config, days
from plaza.account import accounts, moderation
from plaza.domain import Profile

MEMBER = "member@plaza.example"
SECOND_MEMBER = "member2@plaza.example"
MODERATOR = "moderator@plaza.example"
ADMIN = "admin@plaza.example"
FLAGGED_MEMBER = "member3@plaza.example"
PASSWORD = "plaza-demo"


def seed(s):
    if not config.is_development():
        admin_email = config.get("plaza.admin.email", "")
        admin_password = config.get("plaza.admin.password", "")
        if len(admin_email) > 0 and len(admin_password) >= 8:
            _add(s, accounts.email(admin_email), admin_password, "Administrator", "+10000000", False, True, 0)
        return
    _add(s, MEMBER, PASSWORD, "Morgan Member", "+15550100", False, False, 0)
    _add(s, SECOND_MEMBER, PASSWORD, "Robin Member", "+15550106", False, False, 11)
    _add(s, MODERATOR, PASSWORD, "Mika Moderator", "+15550101", True, False, 20)
    _add(s, ADMIN, PASSWORD, "Alex Admin", "+15550103", False, True, 30)
    flag = not accounts.exists(s, FLAGGED_MEMBER)
    _add(s, FLAGGED_MEMBER, PASSWORD, "Rae Member", "+15550107", False, False, 6)
    if flag:
        _flag(s, FLAGGED_MEMBER, "Three reported posts in one week", 3)


def _flag(s, username, why, days_ago):
    profile = s.get(Profile, username)
    profile.flagged = 1
    profile.flag_reason = why
    moderation.record(s, username, MODERATOR, moderation.FLAG, why, clock.wall() - days_ago * days.MILLIS)
    s.commit()


def _add(s, username, password, name, phone, moderator, admin, days_ago):
    if accounts.exists(s, username):
        return
    try:
        accounts.create(s, username, password, name, phone, True, moderator, admin,
                        clock.wall() - days_ago * days.MILLIS)
        s.commit()
    except Exception:
        # Two servers started together against a new database both find no
        # account and both make one; the second insert fails on the name. The
        # account the other server made is the one wanted. Any other failure
        # leaves no account, and is the start-up's to report.
        s.rollback()
        if not accounts.exists(s, username):
            raise
