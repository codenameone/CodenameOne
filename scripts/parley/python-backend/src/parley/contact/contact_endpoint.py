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

"""``ContactEndpoint``: ``ContactApi``'s routes."""
from flask import Blueprint, request

from parley.contact import contacts
from parley.web import body, caller, endpoint

bp = Blueprint("contacts", __name__)


@bp.route("/api/contacts/search", methods=["GET"])
@endpoint(limit=("search", 60, 60, "principal"))
def search(s):
    return contacts.search(s, caller(), request.args.get("q"))


@bp.route("/api/contacts/<username>", methods=["GET"])
@endpoint()
def contact(s, username):
    return contacts.contact(s, caller(), username)


@bp.route("/api/blocks", methods=["GET"])
@endpoint()
def blocked(s):
    return contacts.blocked(s, caller())


@bp.route("/api/blocks/<username>", methods=["PUT"])
@endpoint()
def block(s, username):
    return contacts.block(s, caller(), username)


@bp.route("/api/blocks/<username>", methods=["DELETE"])
@endpoint()
def unblock(s, username):
    return contacts.unblock(s, caller(), username)


@bp.route("/api/reports", methods=["POST"])
@endpoint(limit=("reports", 20, 3600, "principal"))
def report(s):
    return contacts.report(s, caller(), body())
