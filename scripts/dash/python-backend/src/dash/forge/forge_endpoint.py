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
"""``ForgeEndpoint``: ``ForgeApi``'s routes."""
from flask import Blueprint, request

from dash import ids, security
from dash.forge import forge
from dash.web import body, caller, endpoint, number, string

bp = Blueprint("forge", __name__)


def _admin(s):
    return ids.ADMIN in security.roles_of(s, caller())


@bp.route("/api/forge/packs", methods=["GET"])
@endpoint()
def packs(s):
    return forge.list_packs(s, caller(), request.args.get("scope"))


@bp.route("/api/forge/packs/<id>", methods=["GET"])
@endpoint()
def pack(s, id):
    return forge.pack(s, caller(), _admin(s), id)


@bp.route("/api/forge/packs/<id>/versions/<int:version>", methods=["GET"])
@endpoint()
def version(s, id, version):
    return forge.version(s, caller(), _admin(s), id, version)


@bp.route("/api/forge/drafts/<id>", methods=["GET"])
@endpoint()
def draft(s, id):
    return forge.draft(s, caller(), id)


@bp.route("/api/forge/drafts", methods=["POST"])
@endpoint()
def save_draft(s):
    return forge.save_draft(s, caller(), string(body(), "content"))


@bp.route("/api/forge/drafts/<id>/publish", methods=["POST"])
@endpoint()
def publish(s, id):
    return forge.publish(s, caller(), id)


@bp.route("/api/forge/drafts/<id>/delete", methods=["POST"])
@endpoint()
def delete(s, id):
    return forge.delete(s, caller(), False, id)


@bp.route("/api/forge/packs/<id>/fork", methods=["POST"])
@endpoint()
def fork(s, id):
    return forge.fork(s, caller(), _admin(s), id, string(body(), "newId"))


@bp.route("/api/forge/rate", methods=["POST"])
@endpoint()
def rate(s):
    b = body()
    return forge.rate(s, caller(), string(b, "packId"), number(b, "stars"))


@bp.route("/api/forge/report", methods=["POST"])
@endpoint()
def report(s):
    b = body()
    return forge.report(s, caller(), string(b, "packId"), string(b, "reason"))


@bp.route("/api/forge/assets", methods=["POST"])
@endpoint()
def upload(s):
    return forge.upload(s, caller(), body())


@bp.route("/api/forge/assets/<sha256>", methods=["GET"])
@endpoint()
def asset(s, sha256):
    return forge.download(s, caller(), _admin(s), sha256)


@bp.route("/api/forge/results", methods=["POST"])
@endpoint()
def result(s):
    b = body()
    return forge.result(s, caller(), string(b, "replay"), string(b, "city"))


@bp.route("/api/forge/packs/<id>/stars", methods=["GET"])
@endpoint()
def stars(s, id):
    return forge.stars(s, caller(), id)
