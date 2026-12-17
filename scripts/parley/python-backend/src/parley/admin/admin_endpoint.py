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

"""``AdminEndpoint``: ``AdminApi``'s routes."""
from flask import Blueprint, request

from parley import web
from parley.account import accounts
from parley.admin import reports, statistics
from parley.bridge import bridges
from parley.live import live_hub
from parley.web import body, caller, endpoint

bp = Blueprint("admin", __name__)


@bp.route("/api/admin/stats", methods=["GET"])
@endpoint(auth="admin")
def stats(s):
    return statistics.dashboard(s)


@bp.route("/api/admin/stats/series", methods=["GET"])
@endpoint(auth="admin")
def stats_series(s):
    return statistics.series(s, web.query_number("days"))


@bp.route("/api/admin/users", methods=["GET"])
@endpoint(auth="admin")
def users(s):
    return accounts.all_(s)


@bp.route("/api/admin/users/<username>", methods=["GET"])
@endpoint(auth="admin")
def user(s, username):
    return statistics.user(s, username)


@bp.route("/api/admin/users/<username>/roles", methods=["POST"])
@endpoint(auth="admin")
def set_roles(s, username):
    ask = body()
    out = accounts.set_roles(s, caller(), username, ask is not None and web.boolean(ask, "admin"))
    web.after_commit(s, lambda s2: live_hub.drop(username))
    return out


@bp.route("/api/admin/users/<username>/suspend", methods=["POST"])
@endpoint(auth="admin")
def suspend(s, username):
    ask = body()
    out = accounts.suspend(s, caller(), username, ask is not None and web.boolean(ask, "suspended"),
                           "" if ask is None else web.string(ask, "reason"))
    if out["suspended"]:
        web.after_commit(s, lambda s2: live_hub.drop(username))
    return out


@bp.route("/api/admin/users/<username>/flag", methods=["POST"])
@endpoint(auth="admin")
def flag(s, username):
    ask = body()
    return accounts.flag(s, caller(), username, ask is not None and web.boolean(ask, "flagged"),
                         "" if ask is None else web.string(ask, "reason"))


@bp.route("/api/admin/reports", methods=["GET"])
@endpoint(auth="admin")
def list_reports(s):
    return reports.list_(s, request.args.get("status"))


@bp.route("/api/admin/reports/<id_>/resolve", methods=["POST"])
@endpoint(auth="admin")
def resolve(s, id_):
    ask = body()
    return reports.resolve(s, caller(), id_, "" if ask is None else web.string(ask, "reason"))


@bp.route("/api/admin/bridges", methods=["GET"])
@endpoint(auth="admin")
def list_bridges(s):
    return bridges.all_(s)
