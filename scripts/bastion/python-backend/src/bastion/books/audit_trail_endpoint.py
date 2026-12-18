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
"""``AuditTrailEndpoint``: ``/api/audit/**`` (``AuditApi``) -- the hash
chain's report, the event log, one entity's trail, who read what, and
evidence exports (CSV or JSON, with their SHA-256 in the audit log)."""
import json

from flask import Blueprint, request

from bastion import clock, ids
from bastion.audit import audit
from bastion.books import books
from bastion.books.books_endpoint import clamp, iso, number, read, staff, to
from bastion.web import endpoint

bp = Blueprint("audit_trail", __name__)

EXPORT_PAGE = 200


def _row_dto(r):
    return {"seq": books.num(r, "seq"), "at": books.num(r, "at"), "actor": books.st(r, "actor"),
            "action": books.st(r, "action"), "subject": books.st(r, "subject"), "detail": books.st(r, "detail"),
            "address": books.st(r, "address"), "prevHash": books.st(r, "prev_hash"), "hash": books.st(r, "hash")}


@bp.route("/api/audit/chain", methods=["GET"])
@endpoint(auth="staff")
def chain(s):
    who = staff()
    report = audit.report(s)
    audit.append(s, who, "AUDIT_VERIFIED", "audit",
                 "intact" if report["intact"] else "first broken link #%d" % report["firstBrokenSeq"])
    return report


@bp.route("/api/audit/events", methods=["GET"])
@endpoint(auth="staff")
def events(s):
    a = max(0, number(request.args.get("after"), 0))
    n = clamp(request.args.get("limit"), 100, 500)
    read(s, "audit", "events after #%d" % a)
    return [audit.dto(e) for e in audit.after(s, a, n)]


@bp.route("/api/audit/trail", methods=["GET"])
@endpoint(auth="staff")
def trail(s):
    subject = request.args.get("subject")
    if not subject or len(subject) > 190:
        raise ids.refused(400, "name-entity", "Name the entity to trace")
    read(s, subject, "audit trail")
    return [_row_dto(r) for r in books.rows(s, "SELECT * FROM audit_event WHERE subject = :a OR actor = :b "
                                               "ORDER BY seq DESC LIMIT 500", {"a": subject, "b": subject})]


@bp.route("/api/audit/access-log", methods=["GET"])
@endpoint(auth="staff")
def access_log(s):
    n = clamp(request.args.get("limit"), 100, 500)
    read(s, "access-log", "last %d" % n)
    return [_row_dto(r) for r in books.rows(
        s, "SELECT * FROM audit_event WHERE action IN ('STAFF_READ', 'EVIDENCE_EXPORTED', 'AUDIT_VERIFIED', "
           "'LEDGER_VERIFIED', 'RECONCILED') ORDER BY seq DESC LIMIT %d" % n)]


def csv(found):
    if not found:
        return ""
    out = [",".join(found[0].keys()), "\r\n"]
    for r in found:
        first = True
        for v in r.values():
            out.append("" if first else ",")
            first = False
            number_like = isinstance(v, int) and not isinstance(v, bool)
            t = "" if v is None else ("true" if v is True else "false" if v is False else str(v))
            if not number_like and t and t[0] in "=+-@\t\r":
                t = "'" + t
            if any(c in t for c in ",\"\n\r"):
                t = '"' + t.replace('"', '""') + '"'
            out.append(t)
        out.append("\r\n")
    return "".join(out)


@bp.route("/api/audit/evidence/<name>", methods=["GET"])
@endpoint(auth="staff")
def evidence(s, name):
    fmt = request.args.get("format")
    as_json = fmt is not None and fmt.lower() == "json"
    if fmt and not as_json and fmt.lower() != "csv":
        raise ids.refused(400, "format-csv-json", "The format is csv or json")
    who = staff()
    at = to(request.args.get("asOf"))
    found = []
    if name == "journal":
        after_at = -1
        after_id = ""
        while True:
            page = books.journal_after(s, after_at, after_id, at, EXPORT_PAGE)
            for e in page:
                after_at = e["at"]
                after_id = e["id"]
                for leg in e["legs"]:
                    found.append({"entry_id": e["id"], "posted_at": iso(e["at"]), "kind": e["kind"],
                                  "initiator": e["initiator"], "memo": e["memo"], "reverses": e["reverses"],
                                  "account_id": leg["accountId"], "code": leg["code"],
                                  "account": leg["accountName"], "asset": leg["asset"], "debit": leg["debit"],
                                  "credit": leg["credit"]})
            if len(page) < EXPORT_PAGE:
                break
    elif name == "trial-balance":
        for line in books.trial_balance(s, at)["lines"]:
            found.append({"as_of": iso(at), "code": line["code"], "account": line["name"],
                          "class": line["accountClass"], "asset": line["asset"], "debit": line["debit"],
                          "credit": line["credit"]})
    elif name == "audit-chain":
        after = 0
        while True:
            page = audit.after(s, after, 500)
            for e in page:
                after = e.seq
                if e.at > at:
                    continue
                found.append({"seq": e.seq, "at": iso(e.at), "actor": e.actor, "action": e.action,
                              "subject": e.subject, "detail": e.detail, "address": e.address,
                              "prev_hash": e.prev_hash, "hash": e.hash, "hash_ok": audit.hash_of(e) == e.hash})
            if len(page) < 500:
                break
    else:
        raise ids.refused(404, "not-found", "Not found")
    content = json.dumps(found, separators=(",", ":")) if as_json else csv(found)
    digest = ids.sha256(content)
    audit.append(s, who, "EVIDENCE_EXPORTED", name, "%s as of %d, %d rows, sha256 %s"
                 % ("json" if as_json else "csv", at, len(found), digest))
    return {"name": name, "format": "json" if as_json else "csv",
            "contentType": "application/json" if as_json else "text/csv", "generatedAt": clock.wall(),
            "generatedBy": who, "sha256": digest, "content": content}
