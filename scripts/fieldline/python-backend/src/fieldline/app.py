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

from fieldline import db, jose, security, web
from fieldline.account import account_endpoint, demo_accounts
from fieldline.admin import admin_endpoint
from fieldline.ai import claude_client
from fieldline.field import dispatch_endpoint, field_endpoint
from fieldline.geo import geo, geo_endpoint
from fieldline.live import live_tickets
from fieldline.push import sender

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
    geo.geocoder()
    app = Flask(__name__)
    for bp in (security.bp, account_endpoint.bp, field_endpoint.bp, dispatch_endpoint.bp, geo_endpoint.bp,
               admin_endpoint.bp):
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
