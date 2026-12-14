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
"""``LedgerTest``: the ledger's three rules, and the audit chain's one."""
import pytest
from sqlalchemy import text

import api
from bastion import ids
from bastion.audit import audit
from bastion.ledger import ledger
from bastion.web import Status


def key():
    return "test-" + ids.next_id()


def funded(owner, cents):
    def run(s):
        account = ledger.open_account(s, owner, "USD", ledger.CHECKING, "Checking")
        if cents > 0:
            cash = ledger.system(s, "USD", ledger.SYS_CASH)
            ledger.post(s, key(), "DEPOSIT", owner, "seed", [(cash.id, -cents), (account.id, cents)])
        return account.id, owner
    return api.tx(run)


def balance(account):
    return api.tx(lambda s: ledger.owned(s, account[1], account[0]).balance)


def post(kind, initiator, legs, k=None):
    return api.tx(lambda s: ledger.post(s, k or key(), kind, initiator, "", legs).id)


def books(*owners):
    return api.tx(lambda s: ledger.verify(s, list(owners) + [ledger.BANK]))


def test_a_transfer_moves_money_and_the_books_balance():
    alice = funded("ledger-a1", 10000)
    bob = funded("ledger-b1", 0)
    api.tx(lambda s: ledger.post(s, key(), "TRANSFER", "ledger-a1", "rent", [(alice[0], -2500), (bob[0], 2500)]))
    assert balance(alice) == 7500
    assert balance(bob) == 2500
    assert books("ledger-a1", "ledger-b1") == []


def test_an_unbalanced_entry_is_refused():
    alice = funded("ledger-a2", 10000)
    bob = funded("ledger-b2", 0)
    with pytest.raises(RuntimeError):
        post("TRANSFER", "ledger-a2", [(alice[0], -100), (bob[0], 99)])
    assert balance(alice) == 10000
    assert balance(bob) == 0


def test_an_overdraft_moves_nothing_at_all():
    alice = funded("ledger-a3", 1000)
    bob = funded("ledger-b3", 0)
    with pytest.raises(Status) as refused:
        post("TRANSFER", "ledger-a3", [(bob[0], 1001), (alice[0], -1001)])
    assert refused.value.code == 409
    # bob's leg may be applied before alice's is refused; the rollback has
    # to have taken it back.
    assert balance(bob) == 0
    assert balance(alice) == 1000
    assert books("ledger-a3", "ledger-b3") == []


def test_a_frozen_account_neither_pays_nor_receives():
    alice = funded("ledger-a4", 1000)
    bob = funded("ledger-b4", 0)
    api.tx(lambda s: ledger.freeze(s, bob[0], True))
    with pytest.raises(Status):
        post("TRANSFER", "ledger-a4", [(alice[0], -10), (bob[0], 10)])
    assert balance(alice) == 1000


def test_a_retry_moves_money_once_and_a_reused_key_is_refused():
    alice = funded("ledger-a5", 1000)
    bob = funded("ledger-b5", 0)
    k = key()
    legs = [(alice[0], -300), (bob[0], 300)]
    first = post("TRANSFER", "ledger-a5", legs, k)
    again = post("TRANSFER", "ledger-a5", legs, k)
    assert first == again
    assert balance(alice) == 700
    with pytest.raises(Status) as reused:
        post("TRANSFER", "ledger-a5", [(alice[0], -301), (bob[0], 301)], k)
    assert reused.value.code == 422
    assert balance(alice) == 700


def test_concurrent_spends_cannot_overdraw():
    alice = funded("ledger-a6", 500)
    bob = funded("ledger-b6", 0)
    moved = []

    def spend():
        try:
            post("TRANSFER", "ledger-a6", [(alice[0], -100), (bob[0], 100)])
            moved.append(1)
        except Exception:
            # Insufficient funds, or a busy database: either way nothing
            # moved, which the balances below confirm.
            pass
    api.together([spend] * 8)
    assert len(moved) <= 5, "%d spends of 100 from 500" % len(moved)
    assert balance(alice) == 500 - 100 * len(moved)
    assert balance(bob) == 100 * len(moved)
    assert books("ledger-a6", "ledger-b6") == []


def _edit(detail):
    api.tx(lambda s: s.execute(text("UPDATE audit_event SET detail = :d WHERE actor = :a AND subject = :s"),
                               {"d": detail, "a": "audit-1", "s": "one"}))


def test_the_audit_chain_notices_an_edited_row():
    api.tx(lambda s: audit.append(s, "audit-1", "TEST", "one", "first"))
    api.tx(lambda s: audit.append(s, "audit-1", "TEST", "two", "second"))
    assert api.tx(audit.verify) == []
    _edit("rewritten")
    problems = api.tx(audit.verify)
    assert problems
    assert "was changed" in problems[0], problems
    _edit("first")
    assert api.tx(audit.verify) == []
