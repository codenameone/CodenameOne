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
"""``AdminEndpoint``: the administrators' dashboard and account controls."""
from flask import Blueprint

from plaza import web
from plaza.account import accounts
from plaza.admin import statistics
from plaza.live import live_hub
from plaza.web import body, caller, endpoint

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
@endpoint(auth="admin", body=True)
def set_roles(s, username):
    b = body()
    out = accounts.set_roles(s, caller(), username, web.boolean(b, "moderator"), web.boolean(b, "admin"))
    live_hub.drop(username)
    return out


@bp.route("/api/admin/users/<username>/suspend", methods=["POST"])
@endpoint(auth="admin", body=True)
def suspend(s, username):
    b = body()
    out = accounts.suspend(s, caller(), username, web.boolean(b, "suspended"), web.string(b, "reason") or "")
    if out["suspended"]:
        live_hub.drop(username)
    return out


@bp.route("/api/admin/users/<username>/flag", methods=["POST"])
@endpoint(auth="admin", body=True)
def flag(s, username):
    b = body()
    return accounts.flag(s, caller(), username, web.boolean(b, "flagged"), web.string(b, "reason") or "")
