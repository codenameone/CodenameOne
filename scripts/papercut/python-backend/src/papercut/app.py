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
"""The Flask application: every endpoint module's blueprint, the scheduled
chores, and the demo data of the dev and test profiles."""
from flask import Flask

from papercut import db, web
from papercut.account import account_endpoint, demo_accounts
from papercut.admin import admin_endpoint, moderation
from papercut.friends import friends
from papercut.progress import achievements
from papercut.run import run_endpoint, runs
from papercut.shop import shop_endpoint
from papercut import jose, security
from papercut.push import broadcasts
from papercut.shop import receipts

_app = [None]


def create_app():
    """The application, built once per process."""
    if _app[0] is not None:
        return _app[0]
    # A server without a key to sign tokens with, or with push or store
    # settings that are wrong, says so now, as the Java one does.
    jose.check_configuration()
    receipts.validator()
    broadcasts.sender()
    app = Flask(__name__)
    for bp in (security.bp, account_endpoint.bp, run_endpoint.bp, shop_endpoint.bp, friends.bp,
               achievements.bp, admin_endpoint.bp):
        app.register_blueprint(bp)
    # The Java server's @Scheduled jobs, run before a request once they are due.
    web.every(60 * 1000, moderation.lift_expired)
    web.every(10 * 60 * 1000, runs.sweep)
    seed_demo()
    _app[0] = app
    return app


def seed_demo():
    s = db.session()
    try:
        demo_accounts.seed(s)
        s.commit()
    finally:
        s.close()
