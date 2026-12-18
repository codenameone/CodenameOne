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

"""The Flask application: every endpoint module's blueprint, the scheduled
chores, and the demo data of the development profile."""
from flask import Flask

from parley import db, jose, security, services, web
from parley.account import account_endpoint, demo_accounts
from parley.admin import admin_endpoint
from parley.bridge import bridge_endpoint, bridges
from parley.call import call_endpoint, calls
from parley.chat import conversation_endpoint, demo_bot, message_endpoint, messages
from parley.contact import contact_endpoint
from parley.device import device_endpoint
from parley.live import live_tickets
from parley.push import sender

BLUEPRINTS = (security.bp, account_endpoint.bp, conversation_endpoint.bp, message_endpoint.bp,
              contact_endpoint.bp, device_endpoint.bp, call_endpoint.bp, bridge_endpoint.bp,
              admin_endpoint.bp)

_app = [None]


def create_app():
    """The application, built once per process."""
    if _app[0] is not None:
        return _app[0]
    # A server without a key to sign tokens with, or with provider settings
    # that are wrong, says so now, as the Java one does; the app still
    # starts, and every send is refused with the reason.
    jose.check_configuration()
    services.sms()
    sender.sender()
    bridges.register()
    demo_bot.register()
    app = Flask(__name__)
    for bp in BLUEPRINTS:
        app.register_blueprint(bp)
    web.every(30000, messages.reap)
    web.every(15000, calls.reap)
    web.every(60000, live_tickets.sweep)
    seed_demo()
    _app[0] = app
    return app


def seed_demo():
    taken = db.begin_exclusive()
    s = db.session()
    try:
        demo_accounts.seed(s)
        s.commit()
    finally:
        s.close()
        db.end_exclusive(taken)
