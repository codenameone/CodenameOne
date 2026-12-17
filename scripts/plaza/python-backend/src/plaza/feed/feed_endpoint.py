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
"""``FeedEndpoint``, ``PostEndpoint`` and ``MediaFiles``: the feed, post and
media routes."""
from flask import Blueprint, Response, request

from plaza import web
from plaza.feed import feeds, posts
from plaza.media import blob_store
from plaza.domain import Media
from plaza.web import Status, body, caller, endpoint, staff, viewer

bp = Blueprint("feed", __name__)


def _before():
    return request.args.get("before")


@bp.route("/api/feed/home", methods=["GET"])
@endpoint()
def home(s):
    return feeds.home(s, caller(), _before())


@bp.route("/api/feed/latest", methods=["GET"])
@endpoint(auth="optional")
def latest(s):
    return feeds.latest(s, viewer(), staff(), _before())


@bp.route("/api/feed/ranked", methods=["GET"])
@endpoint(auth="optional")
def ranked(s):
    return feeds.ranked(s, web.query_number("page"))


@bp.route("/api/feed/user/<username>", methods=["GET"])
@endpoint(auth="optional")
def user(s, username):
    return feeds.user(s, viewer(), staff(), username, _before())


@bp.route("/api/feed/group/<id>", methods=["GET"])
@endpoint(auth="optional")
def group(s, id):
    return feeds.group(s, viewer(), staff(), id, _before())


@bp.route("/api/feed/tag/<tag>", methods=["GET"])
@endpoint(auth="optional")
def tag(s, tag):
    return feeds.tag(s, tag, _before())


@bp.route("/api/feed/saved", methods=["GET"])
@endpoint()
def saved(s):
    return feeds.saved(s, caller(), _before())


@bp.route("/api/posts", methods=["GET"])
@endpoint(auth="optional")
def get_posts(s):
    return feeds.posts(s, viewer(), staff(), request.args.get("ids"))


@bp.route("/api/posts/counts", methods=["GET"])
@endpoint(auth="optional")
def counts(s):
    return feeds.counts(s, viewer(), staff(), request.args.get("ids"))


@bp.route("/api/posts/mine", methods=["GET"])
@endpoint()
def mine(s):
    return feeds.mine(s, caller(), request.args.get("ids"))


@bp.route("/api/posts/<id>/comments", methods=["GET"])
@endpoint(auth="optional")
def comments(s, id):
    return feeds.comments(s, viewer(), staff(), id)


@bp.route("/api/posts", methods=["POST"])
@endpoint(body=True)
def publish(s):
    return posts.publish(s, caller(), body())


@bp.route("/api/posts/<id>/remove", methods=["POST"])
@endpoint()
def remove(s, id):
    return posts.remove(s, caller(), id, staff())


@bp.route("/api/posts/<id>/react", methods=["POST"])
@endpoint(body=True)
def react(s, id):
    return posts.react(s, caller(), id, body())


@bp.route("/api/posts/<id>/comments", methods=["POST"])
@endpoint(body=True)
def comment(s, id):
    return posts.comment(s, caller(), id, body())


@bp.route("/api/comments/<id>/remove", methods=["POST"])
@endpoint()
def remove_comment(s, id):
    return posts.remove_comment(s, caller(), id, staff())


@bp.route("/api/reports", methods=["POST"])
@endpoint(body=True)
def report(s):
    return posts.report(s, caller(), body())


@bp.route("/api/media", methods=["POST"])
@endpoint(body=True)
def upload(s):
    return posts.upload(s, caller(), body())


@bp.route("/api/media/<id>", methods=["GET"])
@endpoint(auth="optional")
def media_file(s, id):
    row = s.get(Media, id)
    data = None if row is None else blob_store.get(id)
    if data is None:
        raise Status(404, "No such media")
    r = Response(data, status=200, content_type=row.content_type)
    r.headers["Cache-Control"] = "public, max-age=86400, s-maxage=31536000"
    r.headers["Surrogate-Key"] = "media-" + id
    r.headers["Cache-Tag"] = "media-" + id
    r.headers["X-Content-Type-Options"] = "nosniff"
    return r
