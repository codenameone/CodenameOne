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
"""``AdminEndpoint``: ``AdminApi``'s routes, for administrators only:
accounts, the crew, pay rates, timesheets and the scheduling policy."""
from flask import Blueprint

from fieldline.account import accounts
from fieldline.field import crew, planner, timekeeping
from fieldline.live import live_hub
from fieldline.web import Status, body, caller, endpoint, query_number

bp = Blueprint("admin", __name__)


@bp.route("/api/admin/accounts", methods=["GET"])
@endpoint(auth="admin")
def all_accounts(s):
    return accounts.all_accounts(s)


@bp.route("/api/admin/accounts", methods=["POST"])
@endpoint(auth="admin")
def change_account(s):
    change = body()
    if change is None:
        raise Status(400, "Say which account to change")
    replan = accounts.change(s, caller(), change)
    username = accounts.email(change.get("username"))
    s.commit()
    # A changed account's sockets close, so a role taken away takes effect
    # on the live channel too.
    live_hub.drop(username)
    if replan:
        # By the name colleagues know: the whole crew is told, and the run is kept.
        planner.repair(s, planner.CREW, "Crew changed: " + accounts.describe(s, username)["displayName"], caller())
    return accounts.describe(s, username)


@bp.route("/api/admin/technicians", methods=["GET"])
@endpoint(auth="admin")
def technicians(s):
    return crew.members(s)


@bp.route("/api/admin/technicians", methods=["POST"])
@endpoint(auth="admin")
def change_technician(s):
    saved = crew.change(s, body())
    planner.repair(s, planner.CREW, "Crew changed: " + saved["name"], caller())
    return saved


@bp.route("/api/admin/rates", methods=["GET"])
@endpoint(auth="admin")
def rates(s):
    return timekeeping.rates(s)


@bp.route("/api/admin/rates", methods=["POST"])
@endpoint(auth="admin")
def save_rate(s):
    return timekeeping.save_rate(s, body())


@bp.route("/api/admin/timesheets", methods=["GET"])
@endpoint(auth="admin")
def timesheets(s):
    return timekeeping.timesheets(s, query_number("week"))


@bp.route("/api/admin/policy", methods=["GET"])
@endpoint(auth="admin")
def policy(s):
    return planner.policy_dto(planner.policy(s))


@bp.route("/api/admin/policy", methods=["POST"])
@endpoint(auth="admin")
def change_policy(s):
    return planner.change_policy(s, body(), caller())
