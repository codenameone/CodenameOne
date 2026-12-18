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

"""``ConversationEndpoint``: ``ConversationApi``'s routes."""
from flask import Blueprint

from parley import web
from parley.chat import conversations
from parley.web import Status, body, caller, endpoint

bp = Blueprint("conversations", __name__)


@bp.route("/api/conversations", methods=["GET"])
@endpoint()
def list_(s):
    return conversations.list_(s, caller())


@bp.route("/api/conversations", methods=["POST"])
@endpoint()
def create(s):
    username = caller()
    ask = body()
    try:
        return conversations.create(s, username, ask)
    except Status:
        raise
    except Exception:
        # Two requests made the same direct chat in the same moment and the
        # unique key on its pair of names refused this one's commit: the
        # chat is there now, so ask again and be given it.
        kind = None if ask is None else web.string(ask, "kind")
        if ask is None or not (kind is None or len(kind) == 0 or kind.lower() == conversations.DIRECT.lower()):
            raise
        s.rollback()
        return conversations.create(s, username, ask)


@bp.route("/api/conversations/<id_>", methods=["GET"])
@endpoint()
def get(s, id_):
    return conversations.get(s, caller(), id_)


@bp.route("/api/conversations/<id_>", methods=["PUT"])
@endpoint()
def edit(s, id_):
    return conversations.edit(s, caller(), id_, body())


@bp.route("/api/conversations/<id_>/flags", methods=["PUT"])
@endpoint()
def flags(s, id_):
    return conversations.flags(s, caller(), id_, body())


@bp.route("/api/conversations/<id_>/photo", methods=["PUT"])
@endpoint()
def save_photo(s, id_):
    return conversations.save_photo(s, caller(), id_, body())


@bp.route("/api/conversations/<id_>/photo", methods=["GET"])
@endpoint()
def photo(s, id_):
    return conversations.photo(s, caller(), id_)


@bp.route("/api/conversations/<id_>/members", methods=["POST"])
@endpoint()
def add_member(s, id_):
    return conversations.add_member(s, caller(), id_, body())


@bp.route("/api/conversations/<id_>/members/<username>", methods=["PUT"])
@endpoint()
def set_role(s, id_, username):
    return conversations.set_role(s, caller(), id_, username, body())


@bp.route("/api/conversations/<id_>/members/<username>", methods=["DELETE"])
@endpoint()
def remove_member(s, id_, username):
    return conversations.remove_member(s, caller(), id_, username)


@bp.route("/api/conversations/<id_>/leave", methods=["POST"])
@endpoint()
def leave(s, id_):
    return conversations.leave(s, caller(), id_)


@bp.route("/api/conversations/<id_>/invite", methods=["POST"])
@endpoint()
def invite(s, id_):
    return conversations.invite(s, caller(), id_)


@bp.route("/api/invites/<code>", methods=["GET"])
@endpoint()
def preview(s, code):
    caller()
    return conversations.preview(s, code)


@bp.route("/api/invites/<code>/join", methods=["POST"])
@endpoint()
def join(s, code):
    return conversations.join(s, caller(), code)


@bp.route("/api/conversations/<id_>/devices", methods=["GET"])
@endpoint()
def devices(s, id_):
    return conversations.devices(s, caller(), id_)
