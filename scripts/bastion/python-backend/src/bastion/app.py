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
"""The Flask application: every endpoint module's blueprint, the
hardened response headers, the scheduled chores, and the reference and
demo data."""
from flask import Flask

from bastion import config, db, domain, jose, mfa, security, web, webauthn
from bastion.account import account_endpoint, demo
from bastion.books import admin_endpoint, audit_trail_endpoint, books_endpoint
from bastion.chain import chain
from bastion.exchange import exchange_endpoint, markets
from bastion.money import banking_endpoint, devices, insights_endpoint

_app = [None]


def create_app():
    """The application, built once per process."""
    if _app[0] is not None:
        return _app[0]
    # A server without a key to sign tokens with, or configured for a chain
    # node this edition does not run, says so now.
    config.check_production_settings()
    jose.check_configuration()
    chain.check_configuration()
    mfa.encryption_key()
    devices.check_configuration()
    db.check_isolation()
    app = Flask(__name__)
    for bp in (security.bp, account_endpoint.bp, banking_endpoint.bp, insights_endpoint.bp, exchange_endpoint.bp,
               books_endpoint.bp, admin_endpoint.bp, audit_trail_endpoint.bp, webauthn.bp):
        app.register_blueprint(bp)
    app.after_request(security.hardened)
    # The Java server's @Scheduled jobs, run before a request once due.
    web.every(int(str(config.get("bastion.nonce.purge-ms") or "60000")), devices.purge_expired)
    web.every(int(str(config.get("bastion.market-maker.period-ms") or "15000")), demo.maker_tick)
    web.every(int(str(config.get("bastion.chain.period-ms") or "15000")), chain.tick)
    seed()
    _app[0] = app
    return app


def seed():
    s = db.session()
    try:
        domain.seed_reference_rows(s)
        markets.seed(s)
        demo.seed(s)
        demo.maker_start(s)
        s.commit()
        chain.start(s)
    finally:
        s.close()
