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
chores, the web pages and the demo data of the development profiles."""
from flask import Flask, request
from werkzeug.exceptions import HTTPException

from plaza import db, jose, security, services
from plaza.account import account_endpoint, demo_accounts
from plaza.admin import admin_endpoint
from plaza.feed import demo_content, demo_crowd, feed_endpoint
from plaza.live import live_tickets
from plaza.moderation import moderation_endpoint
from plaza.network import network, network_endpoint
from plaza.pages import feed_caching, web_pages
from plaza.push import sender
from plaza.social import social_endpoint
from plaza import web

BLUEPRINTS = (security.bp, account_endpoint.bp, feed_endpoint.bp, social_endpoint.bp, network_endpoint.bp,
              moderation_endpoint.bp, admin_endpoint.bp, web_pages.bp)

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
    app = Flask(__name__)
    for bp in BLUEPRINTS:
        app.register_blueprint(bp)
    app.register_error_handler(HTTPException, _door)
    app.after_request(feed_caching.after_request)
    app.after_request(web_pages.after_request)
    web.every(60000, live_tickets.sweep)
    demo_crowd.__name__  # registers its chore on import
    seed()
    _app[0] = app
    return app


def _door(error):
    """A path nothing serves is still behind the door, as the Java server's
    ``anyRequest().authenticated()`` has it: a caller who may not ask is
    told so (401 or 403) before being told there is nothing there."""
    path = request.path
    if error.code not in (404, 405) or path.startswith("/web") or path.startswith("/static/"):
        return error
    role = ("MODERATOR", "ADMIN") if path.startswith("/api/moderation/") else (
        "ADMIN" if path.startswith("/api/admin/") else None)
    s = db.session()
    try:
        refused = security.authenticate(s, role, False)
    finally:
        s.close()
    return error if refused is None else refused


def seed():
    s = db.session()
    try:
        network.seed(s)
        s.commit()
        demo_accounts.seed(s)
        s.commit()
        demo_content.seed(s)
        s.commit()
    finally:
        s.close()
