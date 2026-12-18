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
"""``AccountEndpoint``: ``/api/me`` and ``/api/account/**``
(``AccountApi``)."""
from flask import Blueprint

from bastion.account import accounts
from bastion.money import devices
from bastion.web import body, caller, endpoint, string

bp = Blueprint("account", __name__)

REGISTER = ("register", "bastion.register.per-hour", 3600, "ip")
PASSWORD = ("password", 10, 3600, "principal")
MFA = ("mfa", 10, 600, "principal")


@bp.route("/api/account/register", methods=["POST"])
@endpoint(auth=None, limit=REGISTER)
def register(s):
    return accounts.register(s, body())


@bp.route("/api/me", methods=["GET"])
@endpoint()
def me(s):
    return accounts.describe(s, caller())


@bp.route("/api/account/password", methods=["POST"])
@endpoint(limit=PASSWORD)
def change_password(s):
    b = body()
    return accounts.change_password(s, caller(), string(b, "current"), string(b, "replacement"))


@bp.route("/api/account/mfa/totp", methods=["POST"])
@endpoint(limit=MFA)
def start_totp(s):
    return accounts.start_totp(s, caller(), string(body(), "password"))


@bp.route("/api/account/mfa/totp/confirm", methods=["POST"])
@endpoint(limit=MFA)
def confirm_totp(s):
    b = body()
    return accounts.confirm_totp(s, caller(), string(b, "code"), string(b, "password"))


@bp.route("/api/account/mfa/recovery-codes", methods=["POST"])
@endpoint(limit=MFA)
def new_recovery_codes(s):
    return accounts.renew_codes(s, caller(), string(body(), "code"))


@bp.route("/api/account/passkeys", methods=["GET"])
@endpoint()
def passkeys(s):
    return accounts.passkeys(s, caller())


@bp.route("/api/account/passkeys/<passkey_id>/remove", methods=["POST"])
@endpoint()
def remove_passkey(s, passkey_id):
    owner = caller()
    if devices.present():
        devices.require(s, owner)
    else:
        devices.recheck(s, owner, string(body(), "password"))
    return accounts.remove_passkey(s, owner, passkey_id)
