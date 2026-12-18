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
"""``BooksEndpoint`` and ``Staff``: ``/api/books/**``, for administrators
and auditors (``BooksApi``). Every read is itself audited."""
from flask import Blueprint, g, request

from bastion import clock, ids, security
from bastion.audit import audit
from bastion.books import books, chart
from bastion.chain import chain
from bastion.web import endpoint

bp = Blueprint("books", __name__)


def staff():
    """``Staff.name``."""
    if not security.has_role(ids.ADMIN) and not security.has_role(ids.AUDITOR):
        raise ids.refused(403, "staff-only", "Staff only")
    return g.username


def admin():
    """``Staff.admin``."""
    if not security.has_role(ids.ADMIN):
        raise ids.refused(403, "administrators", "Administrators only")
    return g.username


def read(s, what, detail):
    """``Staff.read``: who read what, in the audit log."""
    who = staff()
    audit.append(s, who, "STAFF_READ", what, "" if detail is None else detail)
    return who


def iso(ms):
    """``Staff.iso``: ISO-8601 in UTC, always with milliseconds."""
    import datetime
    t = datetime.datetime(1970, 1, 1) + datetime.timedelta(milliseconds=ms)
    return t.strftime("%Y-%m-%dT%H:%M:%S") + ".%03dZ" % (ms % 1000)


def number(value, fallback):
    if value is None or not value.strip():
        return fallback
    v = ids.parse_long(value.strip())
    if v is None:
        raise ids.refused(400, "not-number", "That is not a number")
    return v


def frm(value):
    f = number(value, 0)
    return 0 if f < 0 else f


def to(value):
    t = number(value, 0)
    return clock.wall() if t <= 0 else t


def clamp(value, fallback, most):
    v = number(value, fallback)
    if v <= 0:
        return fallback
    return min(v, most)


def _arg(name):
    return request.args.get(name)


@bp.route("/api/books/custody", methods=["GET"])
@endpoint(auth="staff")
def custody(s):
    return chain.custody_report(s)


@bp.route("/api/books/chart", methods=["GET"])
@endpoint(auth="staff")
def chart_of_accounts(s):
    staff()
    return chart.all_accounts()


@bp.route("/api/books/journal", methods=["GET"])
@endpoint(auth="staff")
def journal(s):
    f = frm(_arg("from"))
    t = to(_arg("to"))
    n = clamp(_arg("limit"), 50, 200)
    read(s, "journal", "%d..%d limit %d" % (f, t, n))
    return books.journal(s, f, t, n)


@bp.route("/api/books/journal/<entry_id>", methods=["GET"])
@endpoint(auth="staff")
def entry(s, entry_id):
    read(s, entry_id, "journal entry")
    return books.entry(s, entry_id)


@bp.route("/api/books/ledger", methods=["GET"])
@endpoint(auth="staff")
def general_ledger(s):
    f = frm(_arg("from"))
    t = to(_arg("to"))
    code = _arg("code")
    asset = _arg("asset")
    read(s, "ledger:%s:%s" % (ids.java_str(code), ids.java_str(asset)), "%d..%d" % (f, t))
    return books.general_ledger(s, code, asset, f, t)


@bp.route("/api/books/accounts/<account_id>/t-account", methods=["GET"])
@endpoint(auth="staff")
def t_account(s, account_id):
    f = frm(_arg("from"))
    t = to(_arg("to"))
    read(s, account_id, "t-account %d..%d" % (f, t))
    return books.t_account(s, account_id, f, t)


@bp.route("/api/books/trial-balance", methods=["GET"])
@endpoint(auth="staff")
def trial_balance(s):
    t = to(_arg("asOf"))
    read(s, "trial-balance", "as of %d" % t)
    return books.trial_balance(s, t)


@bp.route("/api/books/balance-sheet", methods=["GET"])
@endpoint(auth="staff")
def balance_sheet(s):
    t = to(_arg("asOf"))
    read(s, "balance-sheet", "as of %d" % t)
    return books.balance_sheet(s, t)


@bp.route("/api/books/income-statement", methods=["GET"])
@endpoint(auth="staff")
def income_statement(s):
    f = frm(_arg("from"))
    t = to(_arg("to"))
    read(s, "income-statement", "%d..%d" % (f, t))
    return books.income_statement(s, f, t)


@bp.route("/api/books/reconciliation", methods=["GET"])
@endpoint(auth="staff")
def reconciliation(s):
    who = staff()
    result = books.reconcile(s)
    audit.append(s, who, "RECONCILED", "ledger", "clean" if result["clean"] else "%d breaks" % len(result["breaks"]))
    return result


@bp.route("/api/books/periods", methods=["GET"])
@endpoint(auth="staff")
def periods(s):
    read(s, "periods", "closed periods")
    return books.periods(s)


@bp.route("/api/books/volume", methods=["GET"])
@endpoint(auth="staff")
def volume(s):
    d = clamp(_arg("days"), 30, 366)
    read(s, "volume", "%d days" % d)
    return books.volume(s, d)
