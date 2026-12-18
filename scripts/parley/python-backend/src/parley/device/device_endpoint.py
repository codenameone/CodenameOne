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

"""``DeviceEndpoint``: ``DeviceApi``'s routes."""
from flask import Blueprint

from parley.device import devices
from parley.live import live_hub
from parley.web import after_commit, body, caller, endpoint

bp = Blueprint("devices", __name__)


@bp.route("/api/devices", methods=["POST"])
@endpoint()
def register(s):
    return devices.register(s, caller(), body())


@bp.route("/api/devices", methods=["GET"])
@endpoint()
def list_(s):
    return devices.list_(s, caller())


@bp.route("/api/devices/<id_>", methods=["DELETE"])
@endpoint()
def unlink(s, id_):
    was = devices.unlink(s, caller(), id_)
    after_commit(s, lambda s2: live_hub.drop_device(id_))
    return was


@bp.route("/api/devices/<id_>/prekeys", methods=["POST"])
@endpoint()
def upload_pre_keys(s, id_):
    return devices.upload(s, caller(), id_, body())


@bp.route("/api/devices/<id_>/prekeys/count", methods=["GET"])
@endpoint()
def pre_key_count(s, id_):
    return devices.count(s, caller(), id_)


@bp.route("/api/keys/<username>", methods=["GET"])
@endpoint(limit=("keys", 300, 3600, "principal"))
def bundles(s, username):
    caller()
    return devices.bundles(s, username)


@bp.route("/api/keys/<username>/<device>", methods=["GET"])
@endpoint(limit=("keys", 300, 3600, "principal"))
def bundle(s, username, device):
    caller()
    return devices.bundle(s, username, device)
