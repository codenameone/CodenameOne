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

"""``AdminEndpoint``: ``AdminApi``'s routes, for the owner."""
from flask import Blueprint
from sqlalchemy import func, select

from slate import web
from slate.account import accounts, moderation
from slate.booking import queries, states
from slate.domain import Appointment
from slate.live import live_hub
from slate.web import Status, body, caller, endpoint

bp = Blueprint("admin", __name__)


@bp.route("/api/admin/users", methods=["GET"])
@endpoint(auth="owner")
def users(s):
    return accounts.all_(s)


@bp.route("/api/admin/users/<username>", methods=["GET"])
@endpoint(auth="owner")
def user(s, username):
    described = accounts.describe(s, username)
    count = s.scalar(select(func.count()).select_from(Appointment).where(Appointment.client == username))
    no_shows = s.scalar(select(func.count()).select_from(Appointment).where(
        Appointment.client == username, Appointment.state == states.NO_SHOW))
    return {"user": described, "appointments": int(count), "noShows": int(no_shows),
            "spent": queries.spent(s, username), "events": moderation.events(s, username)}


@bp.route("/api/admin/users/<username>/roles", methods=["POST"])
@endpoint(auth="owner")
def set_roles(s, username):
    roles = body()
    if roles is None:
        raise Status(400, "Say which roles")
    return accounts.set_roles(s, caller(), username, web.boolean(roles, "provider"), web.boolean(roles, "owner"))


@bp.route("/api/admin/users/<username>/suspend", methods=["POST"])
@endpoint(auth="owner")
def suspend(s, username):
    ask = body()
    user_ = accounts.suspend(s, caller(), username, ask is not None and web.boolean(ask, "suspended"),
                             "" if ask is None else web.string(ask, "reason"))
    if user_["suspended"]:
        # The API turns a suspended account away on its next request. A live
        # channel already open makes no further request, so it is closed here.
        s.commit()
        live_hub.drop(username)
    return user_


@bp.route("/api/admin/users/<username>/flag", methods=["POST"])
@endpoint(auth="owner")
def flag(s, username):
    ask = body()
    return accounts.flag(s, caller(), username, ask is not None and web.boolean(ask, "flagged"),
                         "" if ask is None else web.string(ask, "reason"))
