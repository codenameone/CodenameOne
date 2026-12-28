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
"""``DemoAccounts``: the equipment manuals on every profile; on the dev and
test profiles a dispatcher, an admin and two technicians (password
``fieldline-demo``) and, the first time, the demo crew, sites and a week of
calls, optimized. On any other profile, when ``fieldline.admin.email`` and
``fieldline.admin.password`` are set, the first administrator."""
from fieldline import clock, config
from fieldline.account import accounts

DISPATCHER = "dispatch@fieldline.example"
TECHNICIAN = "tech@fieldline.example"
SECOND_TECHNICIAN = "tech2@fieldline.example"
ADMIN = "admin@fieldline.example"
PASSWORD = "fieldline-demo"


def seed(s):
    from fieldline.field import demo_field
    demo_field.manual_rows(s)
    s.commit()
    if not config.is_development():
        admin_email = config.get("fieldline.admin.email", "")
        admin_password = config.get("fieldline.admin.password", "")
        if len(admin_email) > 0 and len(admin_password) >= 8 and not accounts.exists(s, accounts.email(admin_email)):
            accounts.create(s, accounts.email(admin_email), admin_password, "Administrator", "", False, True, True,
                            clock.wall())
            s.commit()
        return
    now = clock.wall()
    if not accounts.exists(s, DISPATCHER):
        accounts.create(s, DISPATCHER, PASSWORD, "Morgan Reyes", "+15550200", False, True, False, now)
    if not accounts.exists(s, ADMIN):
        accounts.create(s, ADMIN, PASSWORD, "Alex Admin", "+15550203", False, True, True, now)
    if not accounts.exists(s, TECHNICIAN):
        accounts.create(s, TECHNICIAN, PASSWORD, "Dana Okafor", "+15550201", True, False, False, now)
    if not accounts.exists(s, SECOND_TECHNICIAN):
        accounts.create(s, SECOND_TECHNICIAN, PASSWORD, "Sam Whitaker", "+15550202", True, False, False, now)
    s.commit()
    # Each time: it goes on where a first start was stopped.
    demo_field.seed(s, [TECHNICIAN, SECOND_TECHNICIAN])
