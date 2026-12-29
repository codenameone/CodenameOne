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
"""``GeoEndpoint``: ``GeoApi``'s routes, place search and reverse lookup."""
import sys

from flask import Blueprint, request

from fieldline import db
from fieldline.geo import geo
from fieldline.web import Status, endpoint, query_number

bp = Blueprint("geo", __name__)


@bp.route("/api/geo/search", methods=["GET"])
@endpoint(limit=(120, 60, "principal"))
def search(s):
    text = request.args.get("q", "").strip()
    lat = query_number("lat", False)
    lng = query_number("lng", False)
    if len(text) < 3 or len(text) > 120:
        return []
    try:
        return db.while_away(s, lambda: geo.geocoder().search(text, lat, lng))
    except IOError as failed:
        print("geocoder search failed: %s" % failed, file=sys.stderr)
        raise Status(502, "Search is unavailable right now")


@bp.route("/api/geo/reverse", methods=["GET"])
@endpoint(limit=(120, 60, "principal"))
def reverse(s):
    lat = query_number("lat", False)
    lng = query_number("lng", False)
    if not geo.is_point(lat, lng):
        raise Status(400, "That is not a point on the map")
    try:
        found = db.while_away(s, lambda: geo.geocoder().reverse(lat, lng))
    except IOError as failed:
        print("geocoder reverse failed: %s" % failed, file=sys.stderr)
        found = None
    if found is None:
        return geo.place("Dropped pin", "", lat, lng)
    return geo.place(found["name"], found["address"], lat, lng)
