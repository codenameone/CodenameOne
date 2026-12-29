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
"""``LearnEndpoint``: ``LearnApi``'s routes."""
from flask import Blueprint

from lingo.cert import certificates
from lingo.learn import learning, tutor
from lingo.web import body, caller, endpoint

bp = Blueprint("learn", __name__)


@bp.route("/api/courses", methods=["GET"])
@endpoint()
def courses(s):
    return learning.courses(s, caller())


@bp.route("/api/courses/<course_id>", methods=["GET"])
@endpoint()
def course(s, course_id):
    return learning.course(s, caller(), course_id)


@bp.route("/api/courses/<course_id>/enroll", methods=["POST"])
@endpoint()
def enroll(s, course_id):
    return learning.enroll(s, caller(), course_id)


@bp.route("/api/lessons/<lesson_id>/attempt", methods=["POST"])
@endpoint()
def attempt(s, lesson_id):
    return learning.attempt(s, caller(), lesson_id, body())


@bp.route("/api/me/stats", methods=["GET"])
@endpoint()
def stats(s):
    return learning.stats(s, caller())


@bp.route("/api/achievements", methods=["GET"])
@endpoint()
def achievements(s):
    return learning.achievements(s, caller())


@bp.route("/api/leaderboard", methods=["GET"])
@endpoint()
def leaderboard(s):
    return learning.leaderboard(s, caller())


@bp.route("/api/certificates", methods=["GET"])
@endpoint()
def certificate_list(s):
    return certificates.list_of(s, caller())


@bp.route("/api/certificates/<certificate_id>/pdf", methods=["GET"])
@endpoint()
def certificate_pdf(s, certificate_id):
    return certificates.pdf(s, caller(), certificate_id)


@bp.route("/api/verify/<certificate_id>", methods=["GET"])
@endpoint(auth=None, limit=(60, 60, "ip"))
def verify(s, certificate_id):
    return certificates.verify(s, certificate_id)


@bp.route("/api/tutor/reply", methods=["POST"])
@endpoint(limit=(240, 3600, "principal"))
def tutor_reply(s):
    # A model may take a minute to answer, and SQLite is one connection.
    s.commit()
    return tutor.reply(body())
