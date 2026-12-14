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
"""``SocialEndpoint``: ``SocialApi``'s routes."""
from flask import Blueprint, request

from plaza import web
from plaza.social import social
from plaza.web import body, caller, endpoint, staff, viewer

bp = Blueprint("social", __name__)


@bp.route("/api/people/<username>", methods=["GET"])
@endpoint(auth="optional")
def person(s, username):
    return social.person(s, viewer(), staff(), username)


@bp.route("/api/people/<username>/follow", methods=["POST"])
@endpoint()
def follow(s, username):
    return social.follow(s, caller(), username)


@bp.route("/api/people/<username>/unfollow", methods=["POST"])
@endpoint()
def unfollow(s, username):
    return social.unfollow(s, caller(), username)


@bp.route("/api/people/<username>/accept", methods=["POST"])
@endpoint()
def accept(s, username):
    return social.accept(s, caller(), username)


@bp.route("/api/people/<username>/decline", methods=["POST"])
@endpoint()
def decline(s, username):
    return social.decline(s, caller(), username)


@bp.route("/api/people/requests", methods=["GET"])
@endpoint()
def requests(s):
    return social.requests(s, caller())


@bp.route("/api/people/<username>/followers", methods=["GET"])
@endpoint(auth="optional")
def followers(s, username):
    return social.followers(s, viewer(), staff(), username)


@bp.route("/api/people/<username>/following", methods=["GET"])
@endpoint(auth="optional")
def following(s, username):
    return social.following(s, viewer(), staff(), username)


@bp.route("/api/people", methods=["GET"])
@endpoint()
def search(s):
    return social.search(s, caller(), request.args.get("q"))


@bp.route("/api/groups", methods=["GET"])
@endpoint(auth="optional")
def groups(s):
    return social.groups(s, viewer())


@bp.route("/api/groups", methods=["POST"])
@endpoint(body=True)
def create_group(s):
    b = body()
    return social.create_group(s, caller(), None if b is None else web.string(b, "name"),
                               None if b is None else web.string(b, "description"))


@bp.route("/api/groups/<id>/join", methods=["POST"])
@endpoint()
def join(s, id):
    return social.join(s, caller(), id)


@bp.route("/api/groups/<id>/leave", methods=["POST"])
@endpoint()
def leave(s, id):
    return social.leave(s, caller(), id)


@bp.route("/api/notifications", methods=["GET"])
@endpoint()
def notifications(s):
    return social.notifications(s, caller())


@bp.route("/api/notifications/read", methods=["POST"])
@endpoint()
def mark_read(s):
    return social.mark_read(s, caller())
