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
"""``CommunityEndpoint``: ``CommunityApi``'s routes."""
from flask import Blueprint

from lingo.community import community
from lingo.web import body, caller, endpoint

bp = Blueprint("community", __name__)


@bp.route("/api/courses/<course_id>/comments", methods=["GET"])
@endpoint()
def comments(s, course_id):
    return community.comments(s, course_id)


@bp.route("/api/courses/<course_id>/comments", methods=["POST"])
@endpoint()
def comment(s, course_id):
    return community.comment(s, caller(), course_id, body())


@bp.route("/api/live", methods=["GET"])
@endpoint()
def sessions(s):
    return community.sessions(s, caller())


@bp.route("/api/live/<session_id>/join", methods=["POST"])
@endpoint()
def join(s, session_id):
    return community.join(s, caller(), session_id)


@bp.route("/api/purchases", methods=["POST"])
@endpoint()
def purchase(s):
    return community.purchase(s, caller(), body())


@bp.route("/api/wallet", methods=["GET"])
@endpoint()
def wallet(s):
    return community.wallet(s, caller())
