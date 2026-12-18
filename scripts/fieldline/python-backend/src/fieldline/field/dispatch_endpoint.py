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
"""``DispatchEndpoint``: ``DispatchApi``'s routes, for dispatchers only: the
board, new jobs and intake, re-planning, time off and the staffing view."""
from flask import Blueprint

from fieldline.field import jobs, planner
from fieldline.web import Status, body, caller, endpoint, query_number

bp = Blueprint("dispatch", __name__)

# Jobs.DISPATCHER: the caller every job is reachable to.
DISPATCHER = {"username": "", "displayName": "", "dispatcher": True, "techId": ""}


@bp.route("/api/dispatch/board", methods=["GET"])
@endpoint(auth="dispatcher")
def board(s):
    query_number("day")
    query_number("days")
    return jobs.board(s)


@bp.route("/api/dispatch/technicians", methods=["GET"])
@endpoint(auth="dispatcher")
def technicians(s):
    return jobs.board(s)["technicians"]


@bp.route("/api/dispatch/sites", methods=["GET"])
@endpoint(auth="dispatcher")
def sites(s):
    return jobs.sites(s)


@bp.route("/api/dispatch/jobs", methods=["POST"])
@endpoint(auth="dispatcher")
def create_job(s):
    made = jobs.create(s, body())
    planner.repair(s, planner.NEW_JOB, "New job: " + made["title"], caller())
    return jobs.job(s, DISPATCHER, made["id"])


@bp.route("/api/dispatch/jobs/<job_id>/intake", methods=["POST"])
@endpoint(auth="dispatcher")
def intake(s, job_id):
    b = body()
    if b is None or b.get("status") is None:
        raise Status(400, "Which state?")
    return jobs.intake(s, job_id, b.get("status"))


@bp.route("/api/dispatch/optimize", methods=["POST"])
@endpoint(auth="dispatcher")
def optimize(s):
    return planner.optimize(s, caller())


@bp.route("/api/dispatch/absence", methods=["POST"])
@endpoint(auth="dispatcher")
def absence(s):
    return planner.absence(s, body(), caller())


@bp.route("/api/dispatch/move", methods=["POST"])
@endpoint(auth="dispatcher")
def move(s):
    wanted = body()
    v = planner.move(s, wanted, caller())
    job = jobs.job(s, DISPATCHER, wanted.get("jobId")) if v["ok"] else None
    # ValidationDto
    return {"ok": v["ok"], "message": v["message"], "warnings": list(v["warnings"]), "job": job}


@bp.route("/api/dispatch/timeoff", methods=["GET"])
@endpoint(auth="dispatcher")
def time_off(s):
    return jobs.pending_time_off(s)


@bp.route("/api/dispatch/timeoff/<off_id>", methods=["POST"])
@endpoint(auth="dispatcher")
def decide(s, off_id):
    b = body()
    if b is None:
        raise Status(400, "Approve or decline?")
    return planner.decide(s, off_id, b.get("approve") is True, caller())


@bp.route("/api/dispatch/runs", methods=["GET"])
@endpoint(auth="dispatcher")
def runs(s):
    return planner.history(s, 30)


@bp.route("/api/dispatch/staffing", methods=["GET"])
@endpoint(auth="dispatcher")
def staffing(s):
    return planner.staffing(s, query_number("days"))
