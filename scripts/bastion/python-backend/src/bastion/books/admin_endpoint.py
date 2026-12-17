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
"""``AdminEndpoint``: ``/api/admin/**`` (``AdminApi``). Everything that
changes the books asks for the administrator's password again."""
from flask import Blueprint, request
from sqlalchemy import text

from bastion import security
from bastion.audit import audit
from bastion.books import approvals, books
from bastion.books.books_endpoint import admin
from bastion.ledger import ledger
from bastion.web import body, endpoint, number, string

bp = Blueprint("admin", __name__)


def step_up(s, b):
    who = admin()
    security.recheck(s, who, string(b, "password"), "STAFF_STEP_UP_REFUSED", "enter-password-confirm",
                     "Enter your password to confirm")
    return who


@bp.route("/api/admin/audit/verify", methods=["GET"])
@endpoint(auth="admin")
def verify_audit(s):
    who = admin()
    problems = audit.verify(s)
    audit.append(s, who, "AUDIT_VERIFIED", "audit", "intact" if not problems else "%d problems" % len(problems))
    return {"intact": not problems, "problems": problems}


@bp.route("/api/admin/ledger/verify", methods=["GET"])
@endpoint(auth="admin")
def verify_ledger(s):
    who = admin()
    owners = [str(r[0]) for r in s.execute(text("SELECT DISTINCT owner FROM ledger_account")) if r[0] is not None]
    problems = ledger.verify(s, owners)
    audit.append(s, who, "LEDGER_VERIFIED", "ledger", "balanced" if not problems else "%d problems" % len(problems))
    return {"intact": not problems, "problems": problems}


@bp.route("/api/admin/periods/close", methods=["POST"])
@endpoint(auth="admin")
def close_period(s):
    b = body()
    who = step_up(s, b)
    return books.close(s, who, number(b, "through"))


@bp.route("/api/admin/adjustments", methods=["POST"])
@endpoint(auth="admin")
def adjust(s):
    b = body()
    who = step_up(s, b)
    return approvals.adjust(s, who, request.headers.get("Idempotency-Key"), string(b, "accountId"),
                            number(b, "amount"), string(b, "memo"))


@bp.route("/api/admin/journal/<entry_id>/reverse", methods=["POST"])
@endpoint(auth="admin")
def reverse(s, entry_id):
    b = body()
    who = step_up(s, b)
    return approvals.reverse(s, who, request.headers.get("Idempotency-Key"), entry_id, string(b, "memo"))


@bp.route("/api/admin/approvals", methods=["GET"])
@endpoint(auth="admin")
def list_approvals(s):
    admin()
    return approvals.list_all(s)


@bp.route("/api/admin/approvals/<approval_id>/approve", methods=["POST"])
@endpoint(auth="admin")
def approve(s, approval_id):
    who = step_up(s, body())
    return approvals.approve(s, who, approval_id)


@bp.route("/api/admin/approvals/<approval_id>/reject", methods=["POST"])
@endpoint(auth="admin")
def reject(s, approval_id):
    b = body()
    who = step_up(s, b)
    return approvals.reject(s, who, approval_id, string(b, "reason"))
