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
"""``BooksTest``: the books a bank's staff read -- trial balance, balance
sheet, reversals, reconciliation, closing, maker-checker and evidence."""
import json
import time

import pytest
from sqlalchemy import text

import api
from bastion import clock, ids
from bastion.audit import audit
from bastion.books import approvals, books
from bastion.books.audit_trail_endpoint import csv
from bastion.ledger import ledger
from bastion.web import Status


def key():
    return "test-" + ids.next_id()


def now():
    return int(time.time() * 1000)


def funded(owner, cents):
    def run(s):
        account = ledger.open_account(s, owner, "USD", ledger.CHECKING, "Checking")
        cash = ledger.system(s, "USD", ledger.SYS_CASH)
        ledger.post(s, key(), "DEPOSIT", owner, "seed", [(cash.id, -cents), (account.id, cents)])
        return account.id, owner
    return api.tx(run)


def maker(username):
    """A maker is an account with a profile; one without waits for a checker."""
    api.tx(lambda s: s.execute(text("INSERT INTO profile (username, display_name, created_at) VALUES (:u, :d, :c)"),
                               {"u": username, "d": username, "c": now()}))
    return username


def balance(a):
    return api.tx(lambda s: ledger.owned(s, a[1], a[0]).balance)


def rows(sql, params=None):
    return api.tx(lambda s: books.rows(s, sql, params or {}))


def cash_id():
    return api.tx(lambda s: ledger.system(s, "USD", ledger.SYS_CASH).id)


def test_the_demo_history_balances_in_every_asset():
    tb = api.tx(lambda s: books.trial_balance(s, now()))
    assert tb["balanced"]
    usd = False
    for t in tb["totals"]:
        assert t["debits"] == t["credits"], t["asset"]
        usd |= t["asset"] == "USD" and t["debits"] > 0
    assert usd, "the demo history posts USD"
    liability = False
    for line in tb["lines"]:
        # Customer deposits are the bank's liabilities: credit balances.
        if line["code"] == "2000":
            liability = True
            assert line["debit"] == 0
    assert liability
    assert api.tx(lambda s: books.balance_sheet(s, now()))["balanced"]
    # A week ago the books balanced too: every entry is balanced at its date.
    assert api.tx(lambda s: books.trial_balance(s, now() - 7 * books.DAY))["balanced"]
    assert api.tx(lambda s: books.journal(s, 0, now(), 50))


def test_a_reversal_nets_to_zero_and_happens_once():
    alice = funded("books-a1", 10000)
    bob = funded("books-b1", 1)
    paid = api.tx(lambda s: ledger.post(s, key(), "TRANSFER", "books-a1", "rent",
                                        [(alice[0], -2500), (bob[0], 2500)]).id)
    back = api.tx(lambda s: ledger.reverse(s, key(), paid, "admin", "wrong payee").id)
    assert balance(alice) == 10000
    assert balance(bob) == 1
    original = api.tx(lambda s: books.entry(s, paid))
    reversal = api.tx(lambda s: books.entry(s, back))
    assert original["reversedBy"] == back
    assert reversal["reverses"] == paid
    net = sum(leg["credit"] - leg["debit"] for leg in original["legs"] + reversal["legs"])
    assert net == 0
    with pytest.raises(Status) as twice:
        api.tx(lambda s: ledger.reverse(s, key(), paid, "admin", ""))
    assert twice.value.code == 409
    with pytest.raises(Status) as of_reversal:
        api.tx(lambda s: ledger.reverse(s, key(), back, "admin", ""))
    assert of_reversal.value.code == 409


def _nudge(account_id, by):
    api.tx(lambda s: s.execute(text("UPDATE ledger_account SET balance = balance + :b WHERE id = :i"),
                               {"b": by, "i": account_id}))


def test_reconciliation_finds_an_injected_break():
    alice = funded("books-a2", 5000)
    first = api.tx(books.reconcile)
    assert first["clean"], first["breaks"]
    _nudge(alice[0], 7)
    try:
        r = api.tx(books.reconcile)
        assert not r["clean"]
        cached = any(b["type"] == "CACHED_BALANCE" and b["reference"] == alice[0] and b["difference"] == 7
                     for b in r["breaks"])
        control = any(b["type"] == "CONTROL" and b["reference"] == "2000" and b["difference"] == 7
                      for b in r["breaks"])
        assert cached and control, r["breaks"]
    finally:
        _nudge(alice[0], -7)
    assert api.tx(books.reconcile)["clean"]


def today_entries():
    return sum(d["entries"] for d in api.tx(lambda s: books.volume(s, 1)) if d["asset"] == "USD")


def test_escrow_moves_are_not_volume():
    alice = funded("books-v1", 5000)
    hold = api.tx(lambda s: ledger.open_account(s, "books-v1", "USD", ledger.HOLD, "Hold").id)
    before = today_entries()
    api.tx(lambda s: ledger.post(s, key(), "ORDER_HOLD", "books-v1", "BTC-USD BUY", [(alice[0], -700), (hold, 700)]))
    api.tx(lambda s: ledger.post(s, key(), "ORDER_RELEASE", "books-v1", "BTC-USD BUY",
                                 [(hold, -700), (alice[0], 700)]))
    assert today_entries() == before
    cash = cash_id()
    api.tx(lambda s: ledger.post(s, key(), "DEPOSIT", "books-v1", "real", [(cash, -10), (alice[0], 10)]))
    assert today_entries() == before + 1


def _detail(seq, detail):
    api.tx(lambda s: s.execute(text("UPDATE audit_event SET detail = :d WHERE seq = :s"), {"d": detail, "s": seq}))


def test_the_first_broken_link_is_named():
    api.tx(lambda s: audit.append(s, "books-test", "TEST", "one", "first"))
    victim = api.tx(lambda s: audit.append(s, "books-test", "TEST", "two", "second").seq)
    api.tx(lambda s: audit.append(s, "books-test", "TEST", "three", "third"))
    _detail(victim, "rewritten")
    try:
        report = api.tx(audit.report)
        assert not report["intact"]
        assert report["firstBrokenSeq"] == victim
    finally:
        _detail(victim, "second")
    again = api.tx(audit.report)
    assert again["intact"], again["problems"]
    assert again["firstBrokenSeq"] == 0


def test_a_closed_period_is_final():
    alice = funded("books-a3", 1000)
    cash = cash_id()
    through = now() - 60000
    api.tx(lambda s: books.close(s, "books-admin", through))
    with pytest.raises(Status) as closed:
        api.tx(lambda s: ledger.post_at(s, key(), "DEPOSIT", "books-a3", "late", [(cash, -10), (alice[0], 10)],
                                        through - 1))
    assert closed.value.code == 409
    assert balance(alice) == 1000
    with pytest.raises(Status) as again:
        api.tx(lambda s: books.close(s, "books-admin", through))
    assert again.value.code == 400
    # Revenue and expense are zero at the close; their result is retained.
    tb = api.tx(lambda s: books.trial_balance(s, through))
    for line in tb["lines"]:
        if line["code"].startswith("4") or line["code"].startswith("5"):
            assert line["debit"] + line["credit"] == 0, line["code"] + " " + line["asset"]
    assert tb["balanced"]
    assert api.tx(lambda s: books.balance_sheet(s, through))["balanced"]
    # The income statement still shows what the closed period earned.
    assert api.tx(lambda s: books.income_statement(s, 0, through))["lines"]
    # The open period takes postings as before.
    api.tx(lambda s: ledger.post(s, key(), "DEPOSIT", "books-a3", "on time", [(cash, -10), (alice[0], 10)]))
    assert balance(alice) == 1010


# -- HTTP

def test_an_auditor_reads_everything_and_moves_nothing(client):
    auditor = api.token(client, api.AUDITOR)
    for path in ("/api/books/trial-balance", "/api/books/balance-sheet", "/api/books/income-statement",
                 "/api/books/journal?limit=5", "/api/books/chart", "/api/books/reconciliation",
                 "/api/books/volume?days=7", "/api/audit/chain", "/api/audit/access-log",
                 "/api/books/ledger?code=2000&asset=USD", "/api/audit/evidence/trial-balance?format=csv"):
        answer = api.get(client, path, auditor)
        assert answer.status_code == 200, path + " " + api.text(answer)
    assert api.post(client, "/api/admin/adjustments", auditor,
                    {"accountId": "x", "amount": 1, "memo": "", "password": api.PASSWORD},
                    {"Idempotency-Key": key()}).status_code == 403
    assert api.post(client, "/api/transfers", auditor, {"fromAccountId": "x", "toAccountId": "y", "amount": 1},
                    {"Idempotency-Key": key()}).status_code == 403
    assert api.get(client, "/api/accounts", auditor).status_code == 403
    # The reads above are on the record, under the auditor's name.
    log = api.text(api.get(client, "/api/audit/access-log?limit=50", auditor))
    assert api.AUDITOR in log
    assert "STAFF_READ" in log
    # And customers see none of it.
    customer = api.token(client, api.CUSTOMER)
    assert api.get(client, "/api/books/trial-balance", customer).status_code == 403
    assert api.get(client, "/api/audit/chain", customer).status_code == 403


def test_a_large_adjustment_needs_a_second_administrator(client):
    target = funded("books-c1", 100)
    admin = api.token(client, api.ADMIN)
    second = api.token(client, api.SECOND_ADMIN)
    body = {"accountId": target[0], "amount": 500000, "memo": "goodwill", "password": api.PASSWORD}
    wrong = api.post(client, "/api/admin/adjustments", admin, dict(body, password="not-the-password"),
                     {"Idempotency-Key": key()})
    assert wrong.status_code == 403
    made = api.post(client, "/api/admin/adjustments", admin, body, {"Idempotency-Key": key()})
    assert made.status_code == 200, api.text(made)
    approval = api.parse(made)
    assert approval["status"] == "PENDING"
    assert balance(target) == 100
    approve = "/api/admin/approvals/" + approval["id"] + "/approve"
    decision = {"password": api.PASSWORD, "reason": "ok"}
    assert api.post(client, approve, admin, decision).status_code == 403
    assert balance(target) == 100
    # The refusal is on the record: it is not rolled back with the request.
    assert len(rows("SELECT seq FROM audit_event WHERE action = :a AND subject = :s",
                    {"a": "APPROVAL_REFUSED", "s": approval["id"]})) == 1
    approved = api.post(client, approve, second, decision)
    assert approved.status_code == 200, api.text(approved)
    assert api.parse(approved)["status"] == "EXECUTED"
    assert balance(target) == 500100
    assert api.post(client, approve, second, decision).status_code == 409
    # Below the threshold it posts at once, by one administrator.
    small = api.post(client, "/api/admin/adjustments", admin, dict(body, amount=-50), {"Idempotency-Key": key()})
    assert api.parse(small)["status"] == "EXECUTED"
    assert balance(target) == 500050
    trail = api.parse(api.get(client, "/api/audit/trail?subject=" + approval["id"], admin))
    assert len(trail) >= 2, trail


def test_customers_get_their_chart_data(client):
    customer = api.token(client, api.CUSTOMER)
    accounts = api.parse(api.get(client, "/api/accounts", customer))
    account_id = accounts[0]["id"]
    history = api.parse(api.get(client, "/api/accounts/" + account_id + "/balance-history?days=14", customer))
    assert len(history) == 14
    candles = api.parse(api.get(client, "/api/exchange/markets/BTC-USD/candles?interval=3600000&limit=240",
                                customer))
    assert len(candles) > 24, "candles: %d" % len(candles)
    flow = api.parse(api.get(client, "/api/insights/cashflow?days=10", customer))
    assert len(flow) == 10
    allocation = api.get(client, "/api/insights/allocation", customer)
    assert allocation.status_code == 200, api.text(allocation)
    assert api.get(client, "/api/accounts/nope/balance-history", customer).status_code == 404


def test_an_unpriced_adjustment_waits_for_a_second_administrator():
    api.tx(lambda s: s.execute(text("INSERT INTO asset (code, name, kind, decimals, enabled) VALUES "
                                    "('TSTU', 'Unpriced test coin', 'CRYPTO', 8, :t)"), {"t": True}))
    coin = api.tx(lambda s: ledger.open_account(s, "books-u1", "TSTU", ledger.WALLET, "Coins").id)
    # No market prices TSTU: the request cannot be valued, so it is not
    # known to be small, and waits.
    who = maker("books-admin-u")
    a = api.tx(lambda s: approvals.adjust(s, who, key(), coin, 1, "unpriced"))
    assert a["status"] == approvals.PENDING
    found = rows("SELECT detail FROM audit_event WHERE subject = :s", {"s": a["id"]})
    assert "unpriced" in str(found), found


def test_splitting_an_adjustment_under_the_threshold_still_needs_a_checker():
    target = funded("books-s1", 100)
    under = approvals.threshold() - 1
    admin = maker("books-admin-s")
    executed = 0
    for i in range(10):
        a = api.tx(lambda s: approvals.adjust(s, admin, key(), target[0], under, "split %d" % i))
        executed += 1 if a["status"] == approvals.EXECUTED else 0
    # The first fits the threshold; the rest add up past it in 24 hours.
    assert executed == 1
    assert balance(target) == 100 + under


def test_concurrent_split_adjustments_still_need_a_checker():
    target = funded("books-c1", 100)
    under = approvals.threshold() - 1
    admin = maker("books-admin-c")
    executed = []
    answered = []

    def call(n):
        def run():
            try:
                a = api.tx(lambda s: approvals.adjust(s, admin, key(), target[0], under, "race %d" % n))
                answered.append(1)
                if a["status"] == approvals.EXECUTED:
                    executed.append(1)
            except Exception:
                # A busy database rolls the request back: nothing posted,
                # which the balance below confirms.
                pass
        return run
    # Holds the window between reading the 24h total and posting open, so
    # the requests really overlap.
    approvals.TEST_ONLY_AFTER_RECENT_TOTAL[0] = lambda: time.sleep(0.1)
    try:
        api.together([call(n) for n in range(8)])
    finally:
        approvals.TEST_ONLY_AFTER_RECENT_TOTAL[0] = None
    assert answered, "no request was answered"
    assert len(executed) <= 1, "%d posted without a checker" % len(executed)
    assert balance(target) == 100 + under * len(executed)
    assert len(rows("SELECT id FROM approval WHERE maker = :m AND status = :s",
                    {"m": admin, "s": approvals.EXECUTED})) == len(executed)


def test_a_maker_with_no_profile_waits_for_a_checker():
    target = funded("books-n1", 100)
    a = api.tx(lambda s: approvals.adjust(s, "books-admin-none", key(), target[0], 1, "x"))
    assert a["status"] == approvals.PENDING


def test_a_long_t_account_lists_the_latest_and_totals_everything():
    many = funded("books-t1", 1)
    cash = cash_id()
    extra = books.LEDGER_LINES + 5

    def drip(s):
        for _ in range(extra):
            ledger.post(s, key(), "DEPOSIT", "books-t1", "drip", [(cash, -1), (many[0], 1)])
    api.tx(drip)
    t = api.tx(lambda s: books.t_account(s, many[0], 0, now()))
    assert t["truncated"]
    assert len(t["debits"]) + len(t["credits"]) == books.LEDGER_LINES
    assert t["totalCredits"] == 1 + extra
    assert t["closingBalance"] == balance(many)
    assert t["credits"][-1]["balance"] == balance(many)


def test_the_journal_evidence_holds_every_entry(client):
    admin = api.token(client, api.ADMIN)
    before = now()
    r = api.get(client, "/api/audit/evidence/journal?format=json&asOf=%d" % before, admin)
    assert r.status_code == 200, api.text(r)
    content = api.parse(r)["content"]
    found = {row["entry_id"] for row in json.loads(content)}
    expected = books.num(rows("SELECT COUNT(*) AS n FROM journal_entry WHERE created_at <= :b", {"b": before})[0], "n")
    assert len(found) == expected


def test_csv_cells_that_a_spreadsheet_would_run_are_quoted():
    out = csv([{"a": "\tcmd", "b": "\r=1", "c": "plain"}])
    assert "'\tcmd" in out, out
    assert "\"'\r=1\"" in out, out
    assert ",plain" in out, out


def test_reading_the_closed_periods_is_on_the_record(client):
    auditor = api.token(client, api.AUDITOR)
    assert api.get(client, "/api/books/periods", auditor).status_code == 200
    assert rows("SELECT seq FROM audit_event WHERE action = :a AND subject = :s AND actor = :w",
                {"a": "STAFF_READ", "s": "periods", "w": api.AUDITOR})
