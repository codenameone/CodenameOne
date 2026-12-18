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
"""``Payees`` and ``Cards``: the people a customer pays and the cards on
their checking accounts."""
import secrets

from sqlalchemy import select, text

from bastion import clock, config, ids
from bastion.web import Status
from bastion.account import accounts
from bastion.audit import audit
from bastion.domain import Card, Payee
from bastion.ledger import ledger
from bastion.money import money

MAX_PAYEES = 200
DAY = 24 * 3600000
DEFAULT_LIMIT = 50000
MAX_LIMIT = 500000


def _hold(s, owner):
    s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": owner})


def payee_dto(p):
    return {"id": p.id, "email": p.username, "nickname": p.nickname, "createdAt": p.created_at,
            "coolingOffUntil": p.created_at + money.cool_off_millis()}


def _nickname(value, fallback):
    v = "" if value is None else value.strip()
    if not v:
        v = fallback
    return v[:80]


def _payees_of(s, owner):
    return list(s.scalars(select(Payee).where(Payee.owner == owner).order_by(Payee.created_at, Payee.id)))


def add_payee(s, owner, req):
    if req is None:
        raise ids.refused(400, "name-payee", "Name the payee")
    try:
        username = accounts.email(req.get("email"))
    except Status:
        raise ids.refused(400, "not-e-mail-address", "That is not an e-mail address")
    if username == owner:
        raise ids.refused(400, "move-money-between-own-accounts", "Move money between your own accounts instead")
    _hold(s, owner)
    known = s.scalars(select(Payee).where(Payee.owner == owner).where(Payee.username == username).limit(1)).first()
    if known is not None and not known.removed:
        raise ids.refused(409, "payee-already-list", "That payee is already on your list")
    if known is not None:
        known.removed = 0
        known.nickname = _nickname(req.get("nickname"), username)
        s.flush()
        audit.append(s, owner, "PAYEE_RESTORED", known.id, username)
        return payee_dto(known)
    now = clock.wall()
    live = 0
    today = 0
    for p in _payees_of(s, owner):
        live += 0 if p.removed else 1
        today += 1 if p.created_at > now - DAY else 0
    if live >= MAX_PAYEES:
        raise ids.refused(409, "remove-payee-before-adding-another", "Remove a payee before adding another")
    if today >= int(str(config.get("bastion.payee.per-day")).strip()):
        raise ids.refused(429, "too-many-new-payees",
                          "You have added as many payees as a day allows; try again tomorrow")
    p = Payee(id=ids.next_id(), owner=owner, username=username, nickname=_nickname(req.get("nickname"), username),
              created_at=now, removed=0)
    s.add(p)
    s.flush()
    audit.append(s, owner, "PAYEE_ADDED", p.id, username)
    return payee_dto(p)


def list_payees(s, owner):
    return [payee_dto(p) for p in _payees_of(s, owner) if not p.removed]


def owned_payee(s, owner, payee_id):
    p = None if payee_id is None else s.get(Payee, payee_id)
    if p is None or p.removed or p.owner != owner:
        raise ids.refused(404, "no-such-payee", "No such payee")
    return p


def rename_payee(s, owner, payee_id, req):
    p = owned_payee(s, owner, payee_id)
    p.nickname = _nickname(None if req is None else req.get("nickname"), p.username)
    s.flush()
    audit.append(s, owner, "PAYEE_RENAMED", payee_id, p.nickname)
    return payee_dto(p)


def remove_payee(s, owner, payee_id):
    p = owned_payee(s, owner, payee_id)
    p.removed = 1
    s.flush()
    audit.append(s, owner, "PAYEE_REMOVED", payee_id, p.username)
    return payee_dto(p)


# -- Cards

def card_dto(c):
    return {"id": c.id, "accountId": c.account_id, "last4": c.last4, "frozen": bool(c.frozen),
            "dailyLimit": c.daily_limit, "createdAt": c.created_at}


def issue_card(s, owner, account):
    if account.kind != ledger.CHECKING:
        raise ids.refused(400, "cards-issued-checking-accounts", "Cards are issued on checking accounts")
    if s.scalars(select(Card).where(Card.account_id == account.id).limit(1)).first() is not None:
        raise ids.refused(409, "account-already-has-card", "That account already has a card")
    r = secrets.token_bytes(2)
    last4 = str(10000 + ((r[0] << 8) | r[1]) % 10000)[1:]
    c = Card(id=ids.next_id(), owner=owner, account_id=account.id, last4=last4, frozen=0,
             daily_limit=DEFAULT_LIMIT, created_at=clock.wall())
    s.add(c)
    s.flush()
    audit.append(s, owner, "CARD_ISSUED", c.id, "account " + account.id + " ending " + last4)
    return card_dto(c)


def list_cards(s, owner):
    return [card_dto(c) for c in s.scalars(select(Card).where(Card.owner == owner)
                                           .order_by(Card.created_at, Card.id))]


def owned_card(s, owner, card_id):
    c = None if card_id is None else s.get(Card, card_id)
    if c is None or c.owner != owner:
        raise ids.refused(404, "no-such-card", "No such card")
    return c


def freeze_card(s, owner, card_id, frozen):
    c = owned_card(s, owner, card_id)
    c.frozen = 1 if frozen else 0
    s.flush()
    audit.append(s, owner, "CARD_FROZEN" if frozen else "CARD_UNFROZEN", card_id, "")
    return card_dto(c)


def limit_card(s, owner, card_id, limit, may_raise):
    if limit is None or limit < 0 or limit > MAX_LIMIT:
        raise ids.refused(400, "card-limit-range", "A card's limit is 0 to {0}", MAX_LIMIT)
    if card_id is not None:
        s.execute(text("UPDATE card SET frozen = frozen WHERE id = :i"), {"i": card_id})
        s.expire_all()
    c = owned_card(s, owner, card_id)
    if limit > c.daily_limit and not may_raise:
        raise ids.refused(403, "needs-device-signature", "This needs a signature from your device: {0}", "missing")
    before = c.daily_limit
    c.daily_limit = limit
    s.flush()
    audit.append(s, owner, "CARD_LIMIT", card_id, "%d -> %d" % (before, limit))
    return card_dto(c)
