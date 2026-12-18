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
"""``DemoAccounts``: on the dev and test profiles, a creator, an admin, two
learners and four classmates (password ``lingo-demo``), the catalogue, the
creator's live sessions and some progress for the leaderboard. On any other
profile, the catalogue's own courses and, when ``lingo.admin.email`` and
``lingo.admin.password`` are set, the first administrator."""
from lingo import clock, config
from lingo.account import accounts
from lingo.learn import catalogue

CREATOR = "creator@lingo.example"
LEARNER = "learner@lingo.example"
SECOND_LEARNER = "learner2@lingo.example"
ADMIN = "admin@lingo.example"
PASSWORD = "lingo-demo"
CLASSMATES = ["Priya Nair", "Tomás Ruiz", "Mei Chen", "Jonas Berg"]


def seed(s):
    if not config.is_development():
        catalogue.seed(s, None)
        admin_email = config.get("lingo.admin.email", "")
        admin_password = config.get("lingo.admin.password", "")
        if len(admin_email) > 0 and len(admin_password) >= 8 and not accounts.exists(s, accounts.email(admin_email)):
            accounts.create(s, accounts.email(admin_email), admin_password, "Administrator", "", False, True, True,
                            clock.wall())
        return
    now = clock.wall()
    if not accounts.exists(s, CREATOR):
        accounts.create(s, CREATOR, PASSWORD, "Lucia Moreno", "+15550200", False, True, False, now)
    if not accounts.exists(s, ADMIN):
        accounts.create(s, ADMIN, PASSWORD, "Alex Admin", "+15550203", False, True, True, now)
    if not accounts.exists(s, LEARNER):
        accounts.create(s, LEARNER, PASSWORD, "Dana Okafor", "+15550201", True, False, False, now)
    if not accounts.exists(s, SECOND_LEARNER):
        accounts.create(s, SECOND_LEARNER, PASSWORD, "Sam Whitaker", "+15550202", True, False, False, now)
    for i in range(len(CLASSMATES)):
        email = "classmate%d@lingo.example" % (i + 1)
        if not accounts.exists(s, email):
            accounts.create(s, email, PASSWORD, CLASSMATES[i], "", True, False, False, now)
    s.flush()
    catalogue.seed(s, CREATOR)
    catalogue.seed_live(s, CREATOR)
    catalogue.seed_progress(s, LEARNER, 2, 180, 4)
    catalogue.seed_progress(s, SECOND_LEARNER, 3, 260, 6)
    for i in range(len(CLASSMATES)):
        catalogue.seed_progress(s, "classmate%d@lingo.example" % (i + 1), 1 + i % 3, 90 + i * 55, 1 + i)
