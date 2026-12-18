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
chores, and the demo data of the development profiles."""
from flask import Flask

from slate import db, jose, security, services, web
from slate.account import account_endpoint, demo_accounts
from slate.admin import admin_endpoint
from slate.booking import booking_endpoint, bookings, demo_business
from slate.live import live_tickets
from slate.owner import owner_endpoint
from slate.pay import payment_endpoint, payments
from slate.provider import provider_endpoint
from slate.push import sender
from slate.sync import calendar_links, ics_page

BLUEPRINTS = (security.bp, account_endpoint.bp, booking_endpoint.bp, payment_endpoint.bp, provider_endpoint.bp,
              owner_endpoint.bp, admin_endpoint.bp, ics_page.bp)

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
    services.payments()
    services.calendar_sources()
    sender.sender()
    app = Flask(__name__)
    for bp in BLUEPRINTS:
        app.register_blueprint(bp)
    web.every(60000, bookings.sweep_holds)
    web.every(600000, bookings.authorize_due)
    web.every(300000, bookings.remind)
    web.every(600000, payments.sweep_setups)
    web.every(60000, live_tickets.sweep)
    web.every(calendar_links.SYNC_MILLIS, calendar_links.sync_all)
    seed_demo()
    _app[0] = app
    return app


def seed_demo():
    s = db.session()
    try:
        demo_business.seed(s)
        s.commit()
    finally:
        s.close()
