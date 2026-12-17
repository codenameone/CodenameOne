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
"""``Approvals``: manual adjustments and reversals, under four eyes.

A request worth more than ``bastion.approval.threshold-usd-cents`` --
counting what the same administrator posted without a checker in the last
day -- waits for a second administrator; a smaller one posts at once. An
unpriced request, or one from an administrator without a profile, always
waits. The maker's profile row is held for the whole request, so two
requests by one maker cannot both slip under the threshold.
"""
from sqlalchemy import text

from bastion import clock, config, ids
from bastion.audit import audit
from bastion.books import books
from bastion.domain import LedgerAccount
from bastion.ledger import ledger

ADJUSTMENT = "ADJUSTMENT"
REVERSAL = "REVERSAL"
PENDING = "PENDING"
EXECUTED = "EXECUTED"
REJECTED = "REJECTED"

# Run between reading the maker's recent total and deciding, by the race
# test only (``Approvals.TEST_ONLY_AFTER_RECENT_TOTAL``).
TEST_ONLY_AFTER_RECENT_TOTAL = [None]


def threshold():
    return int(str(config.get("bastion.approval.threshold-usd-cents")).strip())


def _clip(value):
    return "" if value is None else value[:120]


def _dto(r):
    st = books.st
    num = books.num
    return {"id": st(r, "id"), "kind": st(r, "kind"), "status": st(r, "status"), "maker": st(r, "maker"),
            "checker": st(r, "checker"), "accountId": st(r, "account_id"), "entryId": st(r, "entry_id"),
            "asset": st(r, "asset"), "amount": num(r, "amount"), "usdCents": num(r, "usd_cents"),
            "memo": st(r, "memo"), "resultEntryId": st(r, "result_entry"), "createdAt": num(r, "created_at"),
            "decidedAt": num(r, "decided_at")}


def _hold_maker(s, maker):
    return maker is not None and s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"),
                                           {"u": maker}).rowcount > 0


def _by_key(s, key):
    found = books.rows(s, "SELECT * FROM approval WHERE request_key = :k", {"k": key})
    return _dto(found[0]) if found else None


def get(s, approval_id):
    found = books.rows(s, "SELECT * FROM approval WHERE id = :i", {"i": approval_id})
    if not found:
        raise ids.refused(404, "not-found", "Not found")
    return _dto(found[0])


def list_all(s):
    return [_dto(r) for r in books.rows(s, "SELECT * FROM approval ORDER BY created_at DESC LIMIT 200")]


def adjust(s, maker, idempotency_key, account_id, amount, memo):
    known = _hold_maker(s, maker)
    key = ledger.client_key(maker, idempotency_key)
    account = None if account_id is None else s.get(LedgerAccount, account_id)
    if account is None or not ledger.is_customer(account.kind) or account.kind == ledger.HOLD:
        raise ids.refused(404, "no-such-account", "No such account")
    if amount == 0:
        raise ids.refused(400, "amount-cannot-zero", "An amount cannot be zero")
    earlier = _by_key(s, key)
    if earlier is not None:
        if earlier["kind"] != ADJUSTMENT or account_id != earlier["accountId"] or earlier["amount"] != amount:
            raise ids.refused(422, "idempotency-key-reused",
                              "That Idempotency-Key was already used for a different request")
        return earlier
    usd = books.priced(s, account.asset, -amount if amount < 0 else amount)
    return _create(s, known, ADJUSTMENT, maker, account_id, "", account.asset, amount, usd, _clip(memo), key)


def reverse(s, maker, idempotency_key, entry_id, memo):
    known = _hold_maker(s, maker)
    key = ledger.client_key(maker, idempotency_key)
    e = books.entry(s, entry_id)
    if e["kind"] in (ledger.REVERSAL, ledger.CLOSING):
        raise ids.refused(409, "entry-cannot-reversed", "That entry cannot be reversed")
    if e["reversedBy"]:
        raise ids.refused(409, "entry-already-reversed", "That entry was already reversed")
    earlier = _by_key(s, key)
    if earlier is not None:
        if earlier["kind"] != REVERSAL or entry_id != earlier["entryId"]:
            raise ids.refused(422, "idempotency-key-reused",
                              "That Idempotency-Key was already used for a different request")
        return earlier
    usd = 0
    asset = ""
    for leg in e["legs"]:
        if leg["debit"] > 0:
            v = books.priced(s, leg["asset"], leg["debit"])
            usd = books.UNPRICED if v == books.UNPRICED or usd == books.UNPRICED else usd + v
            asset = asset or leg["asset"]
    return _create(s, known, REVERSAL, maker, "", entry_id, asset, 0, usd, _clip(memo), key)


def approve(s, checker, approval_id):
    a = get(s, approval_id)
    if a["status"] == PENDING and a["maker"] == checker:
        audit.append_now(s, checker, "APPROVAL_REFUSED", approval_id, "maker cannot approve own request")
        raise ids.refused(403, "four-eyes-second-administrator", "A second administrator must approve this")
    a = get(s, approval_id)
    if a["status"] != PENDING:
        raise ids.refused(409, "approval-not-pending", "That request is no longer waiting for approval")
    if a["maker"] == checker:
        raise ids.refused(403, "four-eyes-second-administrator", "A second administrator must approve this")
    if s.execute(text("UPDATE approval SET status = :st, checker = :c, decided_at = :d WHERE id = :i "
                      "AND status = :p"), {"st": EXECUTED, "c": checker, "d": clock.wall(), "i": approval_id,
                                           "p": PENDING}).rowcount != 1:
        raise ids.refused(409, "approval-not-pending", "That request is no longer waiting for approval")
    entry = _execute(s, a)
    s.execute(text("UPDATE approval SET result_entry = :e WHERE id = :i"), {"e": entry, "i": approval_id})
    audit.append(s, checker, a["kind"] + "_APPROVED", approval_id,
                 "maker %s, entry %s, %d USD cents" % (a["maker"], entry, a["usdCents"]))
    return get(s, approval_id)


def reject(s, checker, approval_id, reason):
    a = get(s, approval_id)
    if s.execute(text("UPDATE approval SET status = :st, checker = :c, decided_at = :d WHERE id = :i "
                      "AND status = :p"), {"st": REJECTED, "c": checker, "d": clock.wall(), "i": approval_id,
                                           "p": PENDING}).rowcount != 1:
        raise ids.refused(409, "approval-not-pending", "That request is no longer waiting for approval")
    audit.append(s, checker, a["kind"] + "_REJECTED", approval_id, _clip(reason))
    return get(s, approval_id)


def _describe(a):
    if a["kind"] == REVERSAL:
        return "reverse %s (%d USD cents)" % (a["entryId"], a["usdCents"])
    return "%d %s to %s (%d USD cents)" % (a["amount"], a["asset"], a["accountId"], a["usdCents"])


def _create(s, known, kind, maker, account_id, entry_id, asset, amount, usd, memo, key):
    approval_id = ids.next_id()
    now = clock.wall()
    unpriced = usd == books.UNPRICED
    if unpriced:
        usd = 0
    recent = 0 if unpriced else books.num((books.rows(
        s, "SELECT COALESCE(SUM(usd_cents), 0) AS t FROM approval WHERE maker = :m AND status = :st "
           "AND checker = :c AND created_at > :a", {"m": maker, "st": EXECUTED, "c": "", "a": now - books.DAY})
        or [{}])[0], "t")
    pause = TEST_ONLY_AFTER_RECENT_TOTAL[0]
    if pause is not None:
        pause()
    limit = threshold()
    waits = not known or unpriced or usd > limit - recent
    s.execute(text("INSERT INTO approval (id, kind, status, maker, checker, account_id, entry_id, asset, amount, "
                   "usd_cents, memo, request_key, result_entry, created_at, decided_at) VALUES (:id, :kind, :st, "
                   ":maker, :checker, :acc, :entry, :asset, :amount, :usd, :memo, :key, :result, :created, "
                   ":decided)"),
              {"id": approval_id, "kind": kind, "st": PENDING if waits else EXECUTED, "maker": maker,
               "checker": "", "acc": account_id, "entry": entry_id, "asset": asset, "amount": amount, "usd": usd,
               "memo": memo, "key": key, "result": "", "created": now, "decided": 0 if waits else now})
    a = get(s, approval_id)
    if waits:
        why = (", maker has no profile" if not known else ", unpriced" if unpriced
               else ", %d USD cents posted without a checker in 24h" % recent if recent > 0 else "")
        audit.append(s, maker, kind + "_REQUESTED", approval_id,
                     _describe(a) + why + ", waits for a second administrator")
        return a
    entry = _execute(s, a)
    s.execute(text("UPDATE approval SET result_entry = :e WHERE id = :i"), {"e": entry, "i": approval_id})
    audit.append(s, maker, kind + "_POSTED", approval_id,
                 "%s, within the %d USD cent threshold (%d earlier in 24h), entry %s"
                 % (_describe(a), limit, recent, entry))
    return get(s, approval_id)


def _execute(s, a):
    if a["kind"] == REVERSAL:
        return ledger.reverse(s, "rev:" + a["id"], a["entryId"], a["maker"], a["memo"]).id
    adjust_account = ledger.system(s, a["asset"], ledger.SYS_ADJUST)
    return ledger.post(s, "adj:" + a["id"], ADJUSTMENT, a["maker"], a["memo"] or "Adjustment",
                       [(a["accountId"], a["amount"]), (adjust_account.id, -a["amount"])]).id
