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

"""``PaymentEndpoint``: ``PaymentApi``'s routes."""
from flask import Blueprint

from slate import config
from slate.account import accounts
from slate.pay import payments
from slate.web import body, caller, endpoint

bp = Blueprint("payments", __name__)

HOUR = 3600


@bp.route("/api/payments/config", methods=["GET"])
@endpoint()
def payment_config(s):
    return payments.config(config.get("slate.currency", "USD"))


@bp.route("/api/payments/methods", methods=["GET"])
@endpoint()
def methods(s):
    return payments.methods(s, caller())


@bp.route("/api/payments/methods/setup", methods=["POST"])
@endpoint(limit=("payment-setup", 30, HOUR, "principal"))
def start_setup(s):
    who = caller()
    return payments.start_setup(s, who, accounts.describe(s, who)["displayName"])


@bp.route("/api/payments/methods/setup/<id>/complete", methods=["POST"])
@endpoint()
def complete_setup(s, id):
    return payments.complete_setup(s, caller(), id, body())


@bp.route("/api/payments/methods/<id>/default", methods=["POST"])
@endpoint()
def make_default(s, id):
    return payments.make_default(s, caller(), id)


@bp.route("/api/payments/methods/<id>/remove", methods=["POST"])
@endpoint()
def remove(s, id):
    return payments.remove(s, caller(), id)
