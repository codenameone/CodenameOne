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
"""``Ledger``: double-entry accounts, journal entries and their postings.

Money is a whole number of an asset's minor units. An entry's legs sum to
zero per asset; a customer leg is applied by an update that only changes a
row which is not frozen and stays at or above zero, so two concurrent
withdrawals cannot both spend the same balance. Every entry is keyed by an
idempotency key: the same key with the same request answers the first entry,
with another request 422.
"""
from sqlalchemy import func, select, text, update

from bastion import clock, ids
from bastion.domain import Asset, JournalEntry, LedgerAccount, Posting

BANK = "@bank"
CHECKING = "CHECKING"
SAVINGS = "SAVINGS"
WALLET = "WALLET"
HOLD = "HOLD"
SYS_CASH = "SYS_CASH"
SYS_FEES = "SYS_FEES"
SYS_CHAIN = "SYS_CHAIN"
SYS_CHAIN_TRANSIT = "SYS_CHAIN_TRANSIT"
SYS_NETWORK_FEES = "SYS_NETWORK_FEES"
SYS_EQUITY = "SYS_EQUITY"
SYS_RETAINED = "SYS_RETAINED"
SYS_INTEREST = "SYS_INTEREST"
SYS_ADJUST = "SYS_ADJUST"

REVERSAL = "REVERSAL"
CLOSING = "CLOSING"


def is_system(kind):
    return kind is not None and kind.startswith("SYS_")


def is_customer(kind):
    return kind in (CHECKING, SAVINGS, WALLET, HOLD)


def asset(s, code):
    a = None if code is None else s.get(Asset, code)
    if a is None or not a.enabled:
        raise ids.refused(400, "no-such-asset", "No such asset")
    return a


def assets(s):
    return list(s.scalars(select(Asset).where(Asset.enabled == 1).order_by(Asset.code)))


def open_account(s, owner, asset_code, kind, name, at=None):
    a = asset(s, asset_code)
    if not is_customer(kind) and not is_system(kind):
        raise ids.refused(400, "no-such-kind-account", "No such kind of account")
    if is_system(kind) != (owner == BANK):
        raise ValueError("Only the bank holds SYS_ accounts")
    either = is_system(kind) or kind == HOLD
    if not either and (a.kind == "CRYPTO") != (kind == WALLET):
        raise ids.refused(400, "crypto-held-wallet-fiat-account", "Crypto is held in a wallet, fiat in an account")
    account = LedgerAccount(id=ids.next_id(), owner=owner, asset=a.code, kind=kind, name=name or "",
                            balance=0, frozen=0, created_at=clock.wall() if at is None else at)
    s.add(account)
    s.flush()
    return account


def system(s, asset_code, kind):
    found = s.scalars(select(LedgerAccount).where(LedgerAccount.owner == BANK)
                      .where(LedgerAccount.asset == asset_code).where(LedgerAccount.kind == kind)
                      .order_by(LedgerAccount.created_at, LedgerAccount.id).limit(1)).first()
    return found if found is not None else open_account(s, BANK, asset_code, kind, kind)


def accounts_of(s, owner):
    return list(s.scalars(select(LedgerAccount).where(LedgerAccount.owner == owner)
                          .order_by(LedgerAccount.created_at, LedgerAccount.id)))


def owned(s, owner, account_id):
    a = None if account_id is None else s.get(LedgerAccount, account_id)
    if a is None or a.owner != owner:
        raise ids.refused(404, "no-such-account", "No such account")
    return a


def movable(s, owner, account_id):
    a = owned(s, owner, account_id)
    if a.kind == HOLD:
        raise ids.refused(404, "no-such-account", "No such account")
    return a


def history(s, account_id):
    return list(s.scalars(select(Posting).where(Posting.account_id == account_id)
                          .order_by(Posting.created_at.desc(), Posting.id.desc()).limit(100)))


def entry(s, entry_id):
    return None if entry_id is None else s.get(JournalEntry, entry_id)


def freeze(s, account_id, frozen):
    if s.execute(update(LedgerAccount).where(LedgerAccount.id == account_id)
                 .values(frozen=1 if frozen else 0)).rowcount != 1:
        raise ids.refused(404, "no-such-account", "No such account")
    s.expire_all()


def client_key(owner, key):
    if key is None or len(key) < 16 or len(key) > 80 or ":" in key:
        raise ids.refused(400, "send-idempotency-key-16-80", "Send an Idempotency-Key of 16 to 80 characters")
    return "c:" + ids.sha256(owner + "\n" + key)


def post(s, key, kind, initiator, memo, legs, at=None):
    """Posts ``legs`` -- ``(account id, amount)`` pairs -- as one entry."""
    return _post(s, key, kind, initiator, memo, legs, clock.wall() if at is None else at, False)


def post_at(s, key, kind, initiator, memo, legs, at):
    return _post(s, key, kind, initiator, memo, legs, at, False)


def post_closing(s, key, initiator, memo, legs, at):
    return _post(s, key, CLOSING, initiator, memo, legs, at, True)


def closed_through(s):
    v = s.execute(text("SELECT MAX(closed_through) AS t FROM period_close")).scalar()
    return 0 if v is None else int(v)


def reversed_by(s, entry_id):
    v = s.execute(text("SELECT reversed_by AS r FROM reversal WHERE entry_id = :e"), {"e": entry_id}).first()
    return None if v is None or v[0] is None else str(v[0])


def reverse(s, key, entry_id, initiator, memo):
    original = None if entry_id is None else s.get(JournalEntry, entry_id)
    if original is None:
        raise ids.refused(404, "no-such-entry", "No such journal entry")
    if original.kind in (REVERSAL, CLOSING):
        raise ids.refused(409, "entry-cannot-reversed", "That entry cannot be reversed")
    legs = [(p.account_id, -p.amount) for p in postings_of(s, entry_id)]
    earlier = reversed_by(s, entry_id)
    if earlier is not None:
        retried = _by_key(s, key)
        if retried is not None and retried.id == earlier:
            return retried
        raise ids.refused(409, "entry-already-reversed", "That entry was already reversed")
    e = _post(s, key, REVERSAL, initiator,
              "Reversal of " + entry_id + ("" if not memo else ": " + memo), legs, clock.wall(), False)
    s.execute(text("INSERT INTO reversal (entry_id, reversed_by, at) VALUES (:e, :r, :a)"),
              {"e": entry_id, "r": e.id, "a": e.created_at})
    return e


def _by_key(s, key):
    return s.scalars(select(JournalEntry).where(JournalEntry.idempotency_key == key).limit(1)).first()


def request_hash(kind, memo, legs):
    b = [kind, "|", memo or "", "|"]
    for account_id, amount in legs:
        b.append("%s=%d;" % (ids.java_str(account_id), amount))
    return ids.sha256("".join(b))


def _post(s, key, kind, initiator, memo, legs, at, closing):
    # Pending changes to rows the caller holds are written first: the
    # entry ends by expiring every loaded row, which would drop them.
    s.flush()
    if key is None or len(key) < 16 or len(key) > 80:
        raise ids.refused(400, "send-idempotency-key-16-80", "Send an Idempotency-Key of 16 to 80 characters")
    if legs is None or len(legs) < 2:
        raise ids.refused(400, "entry-needs-two-sides", "An entry needs two sides")
    digest = request_hash(kind, memo, legs)
    earlier = _by_key(s, key)
    if earlier is not None:
        if earlier.request_hash != digest:
            raise ids.refused(422, "idempotency-key-reused",
                              "That Idempotency-Key was already used for a different request")
        return earlier
    if not closing and at <= closed_through(s):
        raise ids.refused(409, "period-closed", "That date is in a closed period")
    per_asset = {}
    touched = {}
    for account_id, amount in legs:
        if amount == 0:
            raise ids.refused(400, "amount-cannot-zero", "An amount cannot be zero")
        account = touched.get(account_id)
        if account is None:
            account = None if account_id is None else s.get(LedgerAccount, account_id)
            if account is None:
                raise ids.refused(404, "no-such-account", "No such account")
            touched[account.id] = account
        total = per_asset.get(account.asset)
        nxt = (0 if total is None else total) + amount
        if total is not None and (nxt > ids.LONG_MAX or nxt < ids.LONG_MIN):
            raise ids.refused(400, "amount-too-large", "That amount is too large")
        per_asset[account.asset] = nxt
    for code, total in per_asset.items():
        if total != 0:
            raise RuntimeError("Unbalanced entry in " + code)
    e = JournalEntry(id=ids.next_id(), idempotency_key=key, request_hash=digest, kind=kind,
                     initiator=initiator or "", memo="" if memo is None else memo[:140], created_at=at)
    s.add(e)
    s.flush()
    for account_id, amount in sorted(legs, key=lambda leg: leg[0]):
        account = touched[account_id]
        if is_system(account.kind):
            applied = s.execute(text("UPDATE ledger_account SET balance = balance + :d WHERE id = :i"),
                                {"d": amount, "i": account.id}).rowcount
        else:
            applied = s.execute(text("UPDATE ledger_account SET balance = balance + :d WHERE id = :i "
                                     "AND frozen = 0 AND balance + :d2 >= 0"),
                                {"d": amount, "d2": amount, "i": account.id}).rowcount
        if applied != 1:
            frozen = s.execute(text("UPDATE ledger_account SET frozen = frozen WHERE id = :i AND frozen = 1"),
                               {"i": account.id}).rowcount
            if frozen > 0:
                raise ids.refused(409, "account-frozen", "That account is frozen")
            raise ids.refused(409, "insufficient-funds", "Insufficient funds")
        s.add(Posting(id=ids.next_id(), entry_id=e.id, account_id=account.id, asset=account.asset,
                      amount=amount, created_at=at))
        s.flush()
    s.expire_all()
    return e


def postings_of(s, entry_id):
    return list(s.scalars(select(Posting).where(Posting.entry_id == entry_id)))


def balance(s, account_id):
    """The balance as the database holds it now."""
    v = s.execute(text("SELECT balance FROM ledger_account WHERE id = :i"), {"i": account_id}).scalar()
    return 0 if v is None else int(v)


def verify(s, owners):
    problems = []
    for a in s.scalars(select(Asset)):
        total = s.execute(select(func.sum(Posting.amount)).where(Posting.asset == a.code)).scalar()
        if total is not None and int(total) != 0:
            problems.append("%s sums to %d, not zero" % (a.code, int(total)))
    for owner in owners:
        rows = s.execute(text("SELECT a.id AS id, a.balance AS balance, COALESCE(SUM(p.amount), 0) AS total "
                              "FROM ledger_account a LEFT JOIN posting p ON p.account_id = a.id "
                              "WHERE a.owner = :o GROUP BY a.id, a.balance"), {"o": owner})
        for row in rows:
            if int(row[2]) != int(row[1]):
                problems.append("account %s holds %d but its postings say %d" % (row[0], int(row[1]), int(row[2])))
    return problems
