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

"""``DemoAccounts``: the accounts a development server starts with."""
from slate import clock, config, days
from slate.account import accounts, moderation
from slate.domain import Profile
from slate.pay import payments

CLIENT = "client@slate.example"
SECOND_CLIENT = "client2@slate.example"
FLAGGED_CLIENT = "client3@slate.example"
PROVIDER = "provider@slate.example"
SECOND_PROVIDER = "provider2@slate.example"
THIRD_PROVIDER = "provider3@slate.example"
OWNER = "owner@slate.example"
PASSWORD = "slate-demo"
DAY = 86400000


def seed(s):
    admin_email = config.get("slate.admin.email", "")
    admin_password = config.get("slate.admin.password", "")
    if not config.is_development():
        if len(admin_email) > 0 and len(admin_password) >= 8:
            _add(s, accounts.email(admin_email), admin_password, "Owner", "+10000000", False, True, 0)
        return
    # The tests sign in as the first client and expect to find them as a new
    # account is: no card saved. Under the `test` profile only the others
    # get one.
    card = config.profile() != "test"
    if _add(s, CLIENT, PASSWORD, "Riley Park", "+15550100", False, False, 120) and card:
        _card(s, CLIENT, "Riley Park")
    _add(s, SECOND_CLIENT, PASSWORD, "Robin Chen", "+15550101", False, False, 3)
    if _add(s, FLAGGED_CLIENT, PASSWORD, "Rae Okafor", "+15550102", False, False, 60):
        _card(s, FLAGGED_CLIENT, "Rae Okafor")
        _flag(s, FLAGGED_CLIENT, "Three late cancellations in two weeks", 4)
    _add(s, PROVIDER, PASSWORD, "Tess Alvarez", "+15550110", True, False, 400)
    _add(s, SECOND_PROVIDER, PASSWORD, "Theo Brooks", "+15550111", True, False, 300)
    _add(s, THIRD_PROVIDER, PASSWORD, "Maya Lindqvist", "+15550114", True, False, 380)
    _add(s, OWNER, PASSWORD, "Olive Hart", "+15550113", False, True, 500)


def _flag(s, username, why, days_ago):
    profile = s.get(Profile, username)
    profile.flagged = 1
    profile.flag_reason = why
    moderation.record(s, username, OWNER, moderation.FLAG, why, clock.wall() - days_ago * DAY)
    s.commit()


def _add(s, username, password, name, phone, provider, owner, days_ago):
    if accounts.exists(s, username):
        return False
    try:
        accounts.create(s, username, password, name, phone, True, provider, owner,
                        clock.wall() - days_ago * DAY)
        s.commit()
        return True
    except Exception:
        # Two servers started together against a new database both find no
        # owner and both make one; the second insert fails on the name. The
        # account the other server made is the one wanted. Any other failure
        # leaves no account, and is the start-up's to report.
        s.rollback()
        if not accounts.exists(s, username):
            raise
        return False


def _card(s, username, name):
    setup = payments.start_setup(s, username, name)
    s.commit()
    if not setup["hosted"]:
        year = int(days.iso(clock.wall())[:4])
        payments.complete_setup(s, username, setup["id"],
                                {"number": "4242424242424242", "expMonth": 12, "expYear": year + 3,
                                 "cvc": "123", "holder": name})
        s.commit()
