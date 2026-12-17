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
"""``FieldEndpoint``: ``FieldApi``'s routes, the technician's side: the day,
a job's status, checklist, photos and signature, availability and time
off, the clock, the position and the assistant."""
from flask import Blueprint

from fieldline.account import accounts
from fieldline.ai import assistant
from fieldline.field import crew, jobs, planner, timekeeping
from fieldline.live import live_hub
from fieldline.web import Status, body, caller, endpoint

bp = Blueprint("field", __name__)


def _me(s):
    return accounts.describe(s, caller())


def double(b, name):
    """A ``double`` field of a body, 0 when absent; 400 when not a number."""
    v = None if b is None else b.get(name)
    if v is None:
        return 0.0
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        raise Status(400, "%s is not a number" % name)
    return float(v)


@bp.route("/api/my/day", methods=["GET"])
@endpoint()
def today(s):
    return jobs.today(s, caller())


@bp.route("/api/my/clock", methods=["POST"])
@endpoint()
def clock(s):
    b = body()
    timekeeping.clock_in_out(s, crew.of(s, caller()).id, b is not None and b.get("in") is True)
    return jobs.today(s, caller())


@bp.route("/api/jobs/<job_id>", methods=["GET"])
@endpoint()
def job(s, job_id):
    return jobs.job(s, _me(s), job_id)


@bp.route("/api/jobs/<job_id>/status", methods=["POST"])
@endpoint()
def set_status(s, job_id):
    b = body()
    if b is None or b.get("status") is None:
        raise Status(400, "Which status?")
    return jobs.set_status(s, _me(s), job_id, b.get("status"), double(b, "lat"), double(b, "lng"))


@bp.route("/api/jobs/<job_id>/checklist", methods=["PUT"])
@endpoint()
def save_checklist(s, job_id):
    return jobs.save_checklist(s, _me(s), job_id, body())


@bp.route("/api/jobs/<job_id>/photos", methods=["POST"])
@endpoint(limit=(120, 3600, "principal"))
def add_photo(s, job_id):
    return jobs.add_photo(s, _me(s), job_id, body())


@bp.route("/api/jobs/<job_id>/photos", methods=["GET"])
@endpoint(limit=(120, 3600, "principal"))
def photos(s, job_id):
    return jobs.photos(s, _me(s), job_id)


@bp.route("/api/jobs/<job_id>/signature", methods=["POST"])
@endpoint()
def sign(s, job_id):
    return jobs.sign(s, _me(s), job_id, body())


@bp.route("/api/jobs/<job_id>/signature", methods=["GET"])
@endpoint()
def signature(s, job_id):
    return jobs.signature(s, _me(s), job_id)


@bp.route("/api/jobs/<job_id>/report", methods=["POST"])
@endpoint()
def draft_report(s, job_id):
    return jobs.draft_report(s, _me(s), job_id)


@bp.route("/api/my/availability", methods=["GET"])
@endpoint()
def availability(s):
    return crew.availability(s, caller())


@bp.route("/api/my/availability", methods=["PUT"])
@endpoint()
def save_availability(s):
    saved = crew.save_availability(s, caller(), body())
    planner.repair(s, planner.AVAILABILITY, _me(s)["displayName"] + " changed their hours", caller())
    return saved


@bp.route("/api/my/timeoff", methods=["GET"])
@endpoint()
def my_time_off(s):
    return crew.my_time_off(s, caller())


@bp.route("/api/my/timeoff", methods=["POST"])
@endpoint()
def request_time_off(s):
    return crew.request_time_off(s, caller(), body())


@bp.route("/api/my/location", methods=["POST"])
@endpoint()
def report_location(s):
    b = body()
    if b is None:
        raise Status(400, "Where?")
    lat = double(b, "lat")
    lng = double(b, "lng")
    tech_id = crew.report_location(s, caller(), lat, lng)
    s.commit()
    live_hub.technician_moved(tech_id, lat, lng)
    # LocationDto: the position as given.
    return {"lat": lat, "lng": lng}


@bp.route("/api/assistant", methods=["POST"])
@endpoint(limit=(120, 3600, "principal"))
def ask(s):
    return assistant.ask(s, _me(s), body())
