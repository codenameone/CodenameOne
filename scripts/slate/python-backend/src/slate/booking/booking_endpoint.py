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

"""``BookingEndpoint``: ``BusinessApi``'s and ``AppointmentApi``'s routes."""
from flask import Blueprint, request

from slate.booking import availability, bookings, waitlists
from slate.catalog import catalog
from slate.domain import Profile
from slate.web import body, caller, endpoint

bp = Blueprint("booking", __name__)

HOUR = 3600


@bp.route("/api/business", methods=["GET"])
@endpoint()
def business(s):
    return catalog.business(s)


@bp.route("/api/business/policy", methods=["GET"])
@endpoint()
def policy(s):
    return catalog.policy(s)


@bp.route("/api/locations", methods=["GET"])
@endpoint()
def locations(s):
    return catalog.locations(s, True)


@bp.route("/api/services", methods=["GET"])
@endpoint()
def services(s):
    return catalog.services(s, True)


@bp.route("/api/providers", methods=["GET"])
@endpoint()
def providers(s):
    return catalog.providers(s, True)


@bp.route("/api/slots", methods=["GET"])
@endpoint()
def slots(s):
    return availability.day_slots(s, caller(), request.args.get("service"), request.args.get("location"),
                                  request.args.get("day"), request.args.get("providers"))


@bp.route("/api/slots/find", methods=["POST"])
@endpoint()
def find_time(s):
    return availability.find(s, caller(), body())


@bp.route("/api/appointments", methods=["GET"])
@endpoint()
def upcoming(s):
    return bookings.upcoming(s, caller())


@bp.route("/api/appointments/history", methods=["GET"])
@endpoint()
def history(s):
    return bookings.history(s, caller())


@bp.route("/api/appointments/<id>", methods=["GET"])
@endpoint()
def appointment(s, id):
    return bookings.mine(s, caller(), id)


@bp.route("/api/appointments/hold", methods=["POST"])
@endpoint(limit=("hold", 60, HOUR, "principal"))
def hold(s):
    me = caller()
    profile = s.get(Profile, me)
    return bookings.hold(s, me, me if profile is None else profile.display_name, body())


@bp.route("/api/appointments/<id>/confirm", methods=["POST"])
@endpoint()
def confirm(s, id):
    return bookings.confirm(s, caller(), id, body())


@bp.route("/api/appointments/<id>/cancel", methods=["POST"])
@endpoint()
def cancel(s, id):
    return bookings.cancel_by_client(s, caller(), id, body())


@bp.route("/api/appointments/<id>/reschedule", methods=["POST"])
@endpoint()
def reschedule(s, id):
    return bookings.reschedule(s, caller(), id, body())


@bp.route("/api/waitlist", methods=["GET"])
@endpoint()
def waitlist(s):
    return waitlists.mine(s, caller())


@bp.route("/api/waitlist", methods=["POST"])
@endpoint()
def join(s):
    return waitlists.join(s, caller(), body())


@bp.route("/api/waitlist/<id>/cancel", methods=["POST"])
@endpoint()
def leave(s, id):
    return waitlists.leave(s, caller(), id)
