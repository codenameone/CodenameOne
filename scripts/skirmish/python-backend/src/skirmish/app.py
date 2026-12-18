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
chores, and the demo data of the development profiles.

An endpoint module is added to ``BLUEPRINTS`` and an ``@Scheduled`` job to
``create_app`` (``web.every``).
"""
from flask import Flask

from skirmish import db, jose, security, web
from skirmish.account import account_endpoint, demo_accounts
from skirmish.admin import admin_endpoint, moderation
from skirmish.forge import forge, forge_endpoint
from skirmish.game import game_endpoint, game_tickets
from skirmish.progress import progress_endpoint
from skirmish.push import sender
from skirmish.shop import receipts, shop_endpoint
from skirmish.social import pipelines, social_endpoint

BLUEPRINTS = (security.bp, account_endpoint.bp, shop_endpoint.bp, progress_endpoint.bp, game_endpoint.bp,
              forge_endpoint.bp, social_endpoint.bp, admin_endpoint.bp)

_app = [None]


def create_app():
    """The application, built once per process."""
    if _app[0] is not None:
        return _app[0]
    # A server without a key to sign tokens with, or with store settings
    # that are wrong, says so now, as the Java one does.
    jose.check_configuration()
    receipts.validator()
    # A push provider that is misconfigured says so now, as the Java one
    # does; the app still starts, and every send is refused with the reason.
    sender.sender()
    app = Flask(__name__)
    for bp in BLUEPRINTS:
        app.register_blueprint(bp)
    web.every(pipelines.EVERY, pipelines.run_all)
    web.every(60000, moderation.lift_expired)
    web.every(60000, game_tickets.sweep)
    seed_official()
    seed_demo()
    _app[0] = app
    return app


def seed_official():
    s = db.session()
    try:
        forge.seed_official(s)
        s.commit()
    finally:
        s.close()


def seed_demo():
    s = db.session()
    try:
        demo_accounts.seed(s)
        s.commit()
    finally:
        s.close()
