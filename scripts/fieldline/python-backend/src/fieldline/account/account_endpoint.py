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
"""``AccountEndpoint``: ``AccountApi``'s routes."""
from flask import Blueprint

from fieldline.account import accounts, preferences
from fieldline.live import live_tickets
from fieldline.push import push_devices
from fieldline.web import Status, body, caller, endpoint

bp = Blueprint("account", __name__)


@bp.route("/api/account/register", methods=["POST"])
@endpoint(auth=None, limit=(20, 3600, "ip"))
def register(s):
    return accounts.register(s, body())


@bp.route("/api/me", methods=["GET"])
@endpoint()
def me(s):
    return accounts.describe(s, caller())


@bp.route("/api/live/ticket", methods=["POST"])
@endpoint()
def live_ticket(s):
    return live_tickets.issue(s, caller())


@bp.route("/api/account/preferences", methods=["GET"])
@endpoint()
def get_preferences(s):
    return preferences.get(s, caller())


@bp.route("/api/account/preferences", methods=["PUT"])
@endpoint()
def save_preferences(s):
    return preferences.save(s, caller(), body())


@bp.route("/api/account/profile", methods=["GET"])
@endpoint()
def profile(s):
    return accounts.profile_of(s, caller())


@bp.route("/api/account/profile", methods=["PUT"])
@endpoint()
def save_profile(s):
    return accounts.save_profile(s, caller(), body())


@bp.route("/api/account/password", methods=["POST"])
@endpoint(limit=(10, 3600, "principal"))
def change_password(s):
    b = body()
    return accounts.change_password(s, caller(), None if b is None else b.get("current"),
                                    None if b is None else b.get("replacement"))


@bp.route("/api/account/delete", methods=["POST"])
@endpoint()
def delete_account(s):
    b = body()
    if b is None:
        # A route with a body parameter answers 400 to a request with none,
        # as the Java server's binding does.
        raise Status(400, "Say the password to close the account")
    return accounts.close(s, caller(), b.get("password"))


@bp.route("/api/account/push", methods=["POST"])
@endpoint()
def register_push(s):
    return push_devices.register(s, caller(), body())


@bp.route("/api/account/push/remove", methods=["POST"])
@endpoint()
def unregister_push(s):
    return push_devices.unregister(s, caller(), body())
