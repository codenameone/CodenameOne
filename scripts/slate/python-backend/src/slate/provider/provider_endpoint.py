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

"""``ProviderEndpoint``: ``ProviderApi``'s routes."""
from flask import Blueprint

from slate import security, web
from slate.booking import bookings
from slate.catalog import catalog
from slate.provider import schedules
from slate.sync import calendar_links
from slate.web import body, caller, endpoint

bp = Blueprint("provider", __name__)


def _owner(s):
    return "OWNER" in security.roles_of(s, caller())


@bp.route("/api/provider/me", methods=["GET"])
@endpoint(auth="provider")
def me(s):
    return catalog.provider(s, caller())


@bp.route("/api/provider/me", methods=["PUT"])
@endpoint(auth="provider")
def save_me(s):
    return catalog.save_provider(s, catalog.as_self(caller(), body()), False)


@bp.route("/api/provider/schedule", methods=["GET"])
@endpoint(auth="provider")
def schedule(s):
    return schedules.schedule_of(s, caller(), web.query_number("from"), web.query_number("days"))


@bp.route("/api/provider/hours", methods=["GET"])
@endpoint(auth="provider")
def hours(s):
    return schedules.week(s, caller())


@bp.route("/api/provider/hours", methods=["PUT"])
@endpoint(auth="provider")
def save_hours(s):
    return schedules.save_week(s, caller(), body())


@bp.route("/api/provider/time-off", methods=["GET"])
@endpoint(auth="provider")
def time_off(s):
    return schedules.time_off(s, caller())


@bp.route("/api/provider/time-off", methods=["POST"])
@endpoint(auth="provider")
def add_time_off(s):
    return schedules.add_time_off(s, caller(), body())


@bp.route("/api/provider/time-off/<id>", methods=["DELETE"])
@endpoint(auth="provider")
def remove_time_off(s, id):
    return schedules.remove_time_off(s, caller(), id)


@bp.route("/api/provider/calendars", methods=["GET"])
@endpoint(auth="provider")
def calendars(s):
    return calendar_links.list_(s, caller())


@bp.route("/api/provider/calendars/config", methods=["GET"])
@endpoint(auth="provider")
def calendar_config(s):
    return calendar_links.config_of(s, caller())


@bp.route("/api/provider/calendars", methods=["POST"])
@endpoint(auth="provider")
def connect(s):
    return calendar_links.connect(s, caller(), body())


@bp.route("/api/provider/calendars/<id>", methods=["DELETE"])
@endpoint(auth="provider")
def disconnect(s, id):
    return calendar_links.disconnect(s, caller(), id)


@bp.route("/api/provider/calendars/<id>/sync", methods=["POST"])
@endpoint(auth="provider")
def sync(s, id):
    return calendar_links.sync(s, caller(), id)


@bp.route("/api/provider/busy", methods=["POST"])
@endpoint(auth="provider", limit=("busy", 120, 3600, "principal"))
def upload_busy(s):
    return calendar_links.upload(s, caller(), body())


@bp.route("/api/provider/appointments/<id>/complete", methods=["POST"])
@endpoint(auth="provider")
def complete(s, id):
    return bookings.complete(s, caller(), _owner(s), id)


@bp.route("/api/provider/appointments/<id>/no-show", methods=["POST"])
@endpoint(auth="provider")
def no_show(s, id):
    return bookings.no_show(s, caller(), _owner(s), id)


@bp.route("/api/provider/appointments/<id>/cancel", methods=["POST"])
@endpoint(auth="provider")
def cancel(s, id):
    return bookings.cancel_by_business(s, caller(), _owner(s), id, body())
