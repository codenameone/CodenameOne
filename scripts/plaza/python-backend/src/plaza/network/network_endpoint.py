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
"""``NetworkEndpoint`` and ``NetworkAdminEndpoint``: the network's settings."""
from flask import Blueprint

from plaza.network import network, presets
from plaza.web import body, caller, endpoint

bp = Blueprint("network", __name__)


@bp.route("/api/network", methods=["GET"])
@endpoint(auth=None)
def get_network(s):
    return network.current(s)


@bp.route("/api/admin/network/presets", methods=["GET"])
@endpoint(auth="admin")
def get_presets(s):
    return presets.all_()


@bp.route("/api/admin/network", methods=["POST"])
@endpoint(auth="admin", body=True)
def publish(s):
    return network.publish(s, caller(), network.dto_of(body()))
