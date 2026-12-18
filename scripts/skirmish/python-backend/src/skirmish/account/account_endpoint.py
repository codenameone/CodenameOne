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
"""``AccountEndpoint``: ``AccountApi``'s routes.

``POST /api/game/ticket`` is the game socket's ticket (``game_tickets``).
"""
from flask import Blueprint

from skirmish.account import accounts
from skirmish.game import game_tickets
from skirmish.push import push_devices
from skirmish.web import body, caller, endpoint, string

bp = Blueprint("account", __name__)

HOUR = 3600


# Opening accounts is the one thing here that costs something each time and
# that a stranger can ask for: 20 an hour from one address.
@bp.route("/api/account/register", methods=["POST"])
@endpoint(auth=None, limit=(20, HOUR, "ip"))
def register(s):
    return accounts.register(s, body())


@bp.route("/api/me", methods=["GET"])
@endpoint()
def me(s):
    return accounts.describe(s, caller())


@bp.route("/api/me/profile", methods=["POST"])
@endpoint()
def save_profile(s):
    return accounts.rename(s, caller(), string(body(), "displayName"))


@bp.route("/api/account/push", methods=["POST"])
@endpoint()
def register_push(s):
    return push_devices.register(s, caller(), body())


@bp.route("/api/account/push/remove", methods=["POST"])
@endpoint()
def unregister_push(s):
    return push_devices.unregister(s, caller(), body())


@bp.route("/api/game/ticket", methods=["POST"])
@endpoint()
def game_ticket(s):
    return game_tickets.issue(s, caller())
