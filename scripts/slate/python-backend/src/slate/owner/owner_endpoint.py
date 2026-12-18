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

"""``OwnerEndpoint``: ``OwnerApi``'s routes."""
from flask import Blueprint, request

from slate import web
from slate.booking import availability
from slate.catalog import catalog
from slate.live import live_hub
from slate.owner import dashboard
from slate.provider import schedules
from slate.web import body, endpoint

bp = Blueprint("owner", __name__)


def _changed(s):
    # The change is committed before the connected screens are told of it.
    s.commit()
    live_hub.slots_changed("", "")


@bp.route("/api/owner/business", methods=["PUT"])
@endpoint(auth="owner")
def save_business(s):
    return catalog.save_business(s, body())


@bp.route("/api/owner/policy", methods=["PUT"])
@endpoint(auth="owner")
def save_policy(s):
    saved = catalog.save_policy(s, body())
    _changed(s)
    return saved


@bp.route("/api/owner/services", methods=["GET"])
@endpoint(auth="owner")
def services(s):
    return catalog.services(s, False)


@bp.route("/api/owner/services", methods=["PUT"])
@endpoint(auth="owner")
def save_service(s):
    saved = catalog.save_service(s, body())
    s.commit()
    live_hub.slots_changed(saved["id"], "")
    return saved


@bp.route("/api/owner/providers", methods=["GET"])
@endpoint(auth="owner")
def providers(s):
    return catalog.providers(s, False)


@bp.route("/api/owner/providers", methods=["PUT"])
@endpoint(auth="owner")
def save_provider(s):
    saved = catalog.save_provider(s, body(), True)
    _changed(s)
    live_hub.schedule_changed(saved["username"])
    return saved


@bp.route("/api/owner/providers/<username>/hours", methods=["GET"])
@endpoint(auth="owner")
def hours(s, username):
    return schedules.week(s, username)


@bp.route("/api/owner/providers/<username>/hours", methods=["PUT"])
@endpoint(auth="owner")
def save_hours(s, username):
    saved = schedules.save_week(s, username, body())
    live_hub.slots_changed("", "")
    return saved


@bp.route("/api/owner/locations", methods=["GET"])
@endpoint(auth="owner")
def locations(s):
    return catalog.locations(s, False)


@bp.route("/api/owner/locations", methods=["PUT"])
@endpoint(auth="owner")
def save_location(s):
    saved = catalog.save_location(s, body())
    _changed(s)
    return saved


@bp.route("/api/owner/resources", methods=["GET"])
@endpoint(auth="owner")
def resources(s):
    return catalog.resources(s)


@bp.route("/api/owner/resources", methods=["PUT"])
@endpoint(auth="owner")
def save_resource(s):
    saved = catalog.save_resource(s, body())
    _changed(s)
    return saved


@bp.route("/api/owner/schedule", methods=["GET"])
@endpoint(auth="owner")
def schedule(s):
    return schedules.day(s, request.args.get("day"))


@bp.route("/api/owner/staffing", methods=["GET"])
@endpoint(auth="owner")
def staffing(s):
    return schedules.days(s, request.args.get("day"), web.query_number("days"))


@bp.route("/api/owner/preview", methods=["POST"])
@endpoint(auth="owner")
def preview(s):
    return availability.preview(s, body())


@bp.route("/api/owner/dashboard", methods=["GET"])
@endpoint(auth="owner")
def get_dashboard(s):
    return dashboard.read(s)
