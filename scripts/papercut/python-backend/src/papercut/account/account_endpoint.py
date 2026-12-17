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
"""``AccountEndpoint``: ``AccountApi``'s routes."""
from flask import Blueprint

from papercut.account import accounts
from papercut.push import push_devices
from papercut.web import Status, body, caller, endpoint, string

bp = Blueprint("account", __name__)


@bp.route("/api/account/register", methods=["POST"])
@endpoint(auth=None, limit=(20, 3600, "ip"))
def register(s):
    b = body()
    if b is None:
        raise Status(400, "Nothing to register")
    return accounts.register(s, string(b, "email"), string(b, "password"), string(b, "displayName"))


@bp.route("/api/me", methods=["GET"])
@endpoint()
def me(s):
    return accounts.me(s, caller())


@bp.route("/api/me/profile", methods=["POST"])
@endpoint()
def save_profile(s):
    b = body()
    if b is not None:
        string(b, "displayName")
        string(b, "quill")
    return accounts.save_profile(s, caller(), b)


@bp.route("/api/account/push", methods=["POST"])
@endpoint()
def register_push(s):
    return push_devices.register(s, caller(), body())


@bp.route("/api/account/push/remove", methods=["POST"])
@endpoint()
def unregister_push(s):
    return push_devices.unregister(s, caller(), body())
