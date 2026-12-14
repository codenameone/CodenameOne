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

"""``AccountEndpoint``: ``AccountApi``'s routes."""
from flask import Blueprint

from parley import web
from parley.account import accounts, phone_verification, preferences
from parley.contact import contacts
from parley.live import live_tickets
from parley.push import push_devices
from parley.web import Status, body, caller, endpoint

bp = Blueprint("account", __name__)


@bp.route("/api/account/register", methods=["POST"])
@endpoint(auth=None, limit=("register", 20, 3600, "ip"))
def register(s):
    return accounts.register(s, body())


@bp.route("/api/me", methods=["GET"])
@endpoint()
def me(s):
    return accounts.describe(s, caller())


@bp.route("/api/account/phone/start", methods=["POST"])
@endpoint(limit=("phone", 10, 600, "principal"))
def start_phone_verification(s):
    return phone_verification.start(s, caller())


@bp.route("/api/account/phone/verify", methods=["POST"])
@endpoint(limit=("phone", 10, 600, "principal"))
def verify_phone(s):
    ask = body()
    return phone_verification.verify(s, caller(), None if ask is None else web.string(ask, "code"))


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
    return accounts.profile(s, caller())


@bp.route("/api/account/profile", methods=["PUT"])
@endpoint()
def save_profile(s):
    return accounts.save_profile(s, caller(), body())


@bp.route("/api/account/password", methods=["POST"])
@endpoint(limit=("password", 10, 3600, "principal"))
def change_password(s):
    change = body()
    return accounts.change_password(s, caller(), None if change is None else web.string(change, "current"),
                                    None if change is None else web.string(change, "replacement"))


@bp.route("/api/account/delete", methods=["POST"])
@endpoint()
def delete_account(s):
    closure = body()
    if closure is None:
        # The framework refuses a request with no body where one is read.
        raise Status(400, "Required request body is missing")
    return accounts.close(s, caller(), web.string(closure, "password"))


@bp.route("/api/account/push", methods=["POST"])
@endpoint()
def register_push(s):
    return push_devices.register(s, caller(), body())


@bp.route("/api/account/push/remove", methods=["POST"])
@endpoint()
def unregister_push(s):
    return push_devices.unregister(s, caller(), body())


@bp.route("/api/account/photo", methods=["PUT"])
@endpoint()
def save_photo(s):
    contacts.save_photo(s, caller(), body())
    return accounts.describe(s, caller())


@bp.route("/api/users/<username>/photo", methods=["GET"])
@endpoint()
def photo(s, username):
    return contacts.photo(s, caller(), username)
