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
"""``AdminEndpoint``: ``AdminApi``'s routes, for administrators only."""
from flask import Blueprint

from lingo.account import accounts
from lingo.web import Status, body, caller, endpoint

bp = Blueprint("admin", __name__)


@bp.route("/api/admin/accounts", methods=["GET"])
@endpoint(auth="admin")
def all_accounts(s):
    return accounts.all_accounts(s)


@bp.route("/api/admin/accounts", methods=["POST"])
@endpoint(auth="admin")
def change_account(s):
    change = body()
    if change is None:
        raise Status(400, "Say which account to change")
    accounts.change(s, caller(), change)
    return accounts.describe(s, change.get("username"))
