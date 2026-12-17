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

from lingo import db, jose, security, web
from lingo.account import account_endpoint, demo_accounts
from lingo.admin import admin_endpoint
from lingo.ai import claude_client
from lingo.community import community_endpoint
from lingo.learn import learn_endpoint
from lingo.live import live_tickets
from lingo.push import sender
from lingo.studio import studio_endpoint
from lingo import media_files
from lingo.cert import verify_page

_app = [None]


def create_app():
    """The application, built once per process."""
    if _app[0] is not None:
        return _app[0]
    # A server without a key to sign tokens with, or with push or AI
    # settings that are wrong, says so now, as the Java one does.
    jose.check_configuration()
    sender.sender()
    claude_client.client()
    app = Flask(__name__)
    for bp in (security.bp, account_endpoint.bp, learn_endpoint.bp, community_endpoint.bp, studio_endpoint.bp,
               admin_endpoint.bp, media_files.bp, verify_page.bp):
        app.register_blueprint(bp)
    # LiveTickets' @Scheduled sweep, run before a request once it is due.
    web.every(60 * 1000, live_tickets.sweep)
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
