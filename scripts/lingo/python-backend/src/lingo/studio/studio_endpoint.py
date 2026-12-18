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
"""``StudioEndpoint``: ``StudioApi``'s routes, for creators only."""
from flask import Blueprint

from lingo.studio import studio
from lingo.web import body, caller, endpoint

bp = Blueprint("studio", __name__)


@bp.route("/api/studio", methods=["GET"])
@endpoint(auth="creator")
def overview(s):
    return studio.studio(s, caller())


@bp.route("/api/studio/courses", methods=["POST"])
@endpoint(auth="creator")
def create_course(s):
    return studio.create_course(s, caller(), body())


@bp.route("/api/studio/courses/<course_id>/lessons", methods=["POST"])
@endpoint(auth="creator")
def add_lesson(s, course_id):
    return studio.add_lesson(s, caller(), course_id, body())


@bp.route("/api/studio/courses/<course_id>/publish", methods=["POST"])
@endpoint(auth="creator")
def publish(s, course_id):
    return studio.publish(s, caller(), course_id)


@bp.route("/api/studio/uploads", methods=["POST"])
@endpoint(auth="creator", limit=(30, 3600, "principal"))
def upload(s):
    return studio.upload(s, caller(), body())


@bp.route("/api/studio/live", methods=["POST"])
@endpoint(auth="creator")
def schedule(s):
    return studio.schedule(s, caller(), body())


@bp.route("/api/studio/live/<session_id>/start", methods=["POST"])
@endpoint(auth="creator")
def start(s, session_id):
    return studio.start(s, caller(), session_id)


@bp.route("/api/studio/live/<session_id>/end", methods=["POST"])
@endpoint(auth="creator")
def end(s, session_id):
    return studio.end(s, caller(), session_id)
