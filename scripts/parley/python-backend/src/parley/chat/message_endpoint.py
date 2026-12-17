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

"""``MessageEndpoint`` and ``MediaEndpoint``: ``MessageApi``'s and
``MediaApi``'s routes."""
from flask import Blueprint

from parley import web
from parley.chat import media, messages
from parley.web import body, caller, endpoint

bp = Blueprint("messages", __name__)


@bp.route("/api/messages", methods=["POST"])
@endpoint(limit=("messages", 120, 60, "principal"))
def send(s):
    return messages.send(s, caller(), body())


@bp.route("/api/messages/<device>", methods=["GET"])
@endpoint()
def sync(s, device):
    return messages.sync(s, caller(), device, web.query_number("limit"))


@bp.route("/api/messages/<device>/ack", methods=["POST"])
@endpoint()
def ack(s, device):
    return messages.ack(s, caller(), device, body())


@bp.route("/api/media", methods=["POST"])
@endpoint(limit=("media", 300, 3600, "principal"))
def upload(s):
    return media.upload(s, caller(), body())


@bp.route("/api/media/<id_>", methods=["GET"])
@endpoint()
def download(s, id_):
    caller()
    return media.download(s, id_)
