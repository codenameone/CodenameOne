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
"""``Money``: every movement of a customer's money -- transfers, payments,
cash, card spending and crypto withdrawals -- with the limits that apply
to money leaving: per payment, per day (fiat sent plus traded), a new
payee's cooling-off allowance, a card's daily limit and the crypto limits.

An outgoing movement first holds the customer's profile row (a no-op
update), so two concurrent payments by one customer queue and each sees
the other's total.
"""
from sqlalchemy.exc import DBAPIError
from sqlalchemy import func, select, text

from bastion import clock, config, ids
from bastion.audit import audit
from bastion.domain import Card, JournalEntry, Trade, Transfer
from bastion.exchange import markets
from bastion.ledger import ledger

DAY = 24 * 3600 * 1000


def _long(key):
    return int(str(config.get(key)).strip())


def parse_fx(fx):
    out = {}
    t = (fx or "").strip()
    for pair in t.split(","):
        pair = pair.strip()
        eq = pair.find("=")
        if eq <= 0:
            if pair:
                raise ValueError("bastion.limit.fx: " + pair)
            continue
        bps = int(pair[eq + 1:].strip())
        if bps <= 0:
            raise ValueError("bastion.limit.fx: " + pair)
        out[pair[:eq].strip()] = bps
    return out


def _fx():
    return parse_fx(config.get("bastion.limit.fx"))


def saturated_add(a, b):
    r = a + b
    return ids.LONG_MAX if r > ids.LONG_MAX else r


def fiat_value(s, code, amount):
    if code == "USD" or amount == 0:
        return amount
    bps = _fx().get(code)
    if bps is None:
        return markets.value(s, code, amount, "USD")
    if amount > ids.LONG_MAX // bps:
        return ids.LONG_MAX
    scaled = amount * bps
    return scaled // 10000 + (1 if scaled % 10000 > 0 else 0)


def has_usd_price(s, asset):
    return asset == "USD" or asset in _fx() or markets.has_price(s, asset, "USD")


def usd_value(s, asset, amount):
    a = ledger.asset(s, asset)
    if a.kind == "FIAT":
        return fiat_value(s, asset, max(amount, 0))
    return markets.value(s, asset, max(amount, 0), "USD")


def _traded_since(s, owner, since):
    total = 0
    for t in s.scalars(select(Trade).where((Trade.buyer == owner) | (Trade.seller == owner))
                       .where(Trade.created_at >= since)):
        m = markets.find(s, t.market)
        if m is None:
            continue
        quote = t.buyer_paid if owner == t.buyer else t.seller_got
        total = saturated_add(total, usd_value(s, m.quote, quote))
    return total


def _sent_since(s, owner, asset, since):
    v = s.execute(select(func.sum(Transfer.amount)).where(Transfer.owner == owner).where(Transfer.asset == asset)
                  .where(Transfer.outgoing == 1).where(Transfer.created_at >= since)).scalar()
    return None if v is None else int(v)


def _through_since(s, via, since, asset=None):
    q = select(func.sum(Transfer.amount)).where(Transfer.via == via).where(Transfer.created_at >= since)
    if asset is not None:
        q = q.where(Transfer.asset == asset)
    v = s.execute(q).scalar()
    return None if v is None else int(v)


def _fiat_sent_since(s, owner, since):
    sent = 0
    for fiat in ledger.assets(s):
        if fiat.kind == "FIAT":
            moved = _sent_since(s, owner, fiat.code, since)
            if moved is not None and moved > 0:
                sent = saturated_add(sent, fiat_value(s, fiat.code, moved))
    return sent


def hold_customer(s, owner):
    s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": owner})


def check_trade(s, owner, value, open_value):
    if value > _long("bastion.limit.per-transfer"):
        raise ids.refused(409, "more-than-payment-may-move", "That is more than one payment may move")
    now = clock.wall()
    sent = saturated_add(saturated_add(value, open_value), _traded_since(s, owner, now - DAY))
    sent = saturated_add(sent, _fiat_sent_since(s, owner, now - DAY))
    if sent > _long("bastion.limit.daily"):
        raise ids.refused(409, "would-pass-limit-day", "That would pass your limit for the day")


def cool_off_millis():
    return _long("bastion.payee.cooloff-hours") * 3600 * 1000


def enforces_devices():
    return str(config.get("bastion.device.policy.enforce")).strip().lower() == "true"


def needs_signature(s, frm, amount, leaves):
    if leaves and enforces_devices():
        return True
    a = ledger.asset(s, frm.asset)
    if a.kind == "FIAT":
        v = fiat_value(s, a.code, max(amount, 0))
    else:
        v = markets.value(s, a.code, max(amount, 0), "USD")
    return v > _long("bastion.stepup.threshold")


def require_trusted(device):
    from bastion.money import devices
    if enforces_devices() and not devices.trusted(device):
        raise ids.refused(403, "device-not-attested",
                          "This device is not attested, or is rooted: it can move money only between your own"
                          " accounts")


class _Move:
    def __init__(self, owner, key, kind, frm, to, via, amount, outgoing, memo, payee):
        self.owner = owner
        self.key = key
        self.kind = kind
        self.frm = frm
        self.to = to
        self.via = via
        self.amount = amount
        self.outgoing = outgoing
        self.memo = memo
        self.payee = payee
        self.card = None
        self.chain_to = None


def internal(s, owner, key, frm, to, amount, memo):
    if frm.id == to.id:
        raise ids.refused(400, "choose-two-different-accounts", "Choose two different accounts")
    if frm.asset != to.asset:
        raise ids.refused(400, "both-accounts-hold-same-currency",
                          "Both accounts must hold the same currency. Use the exchange to convert.")
    return _move(s, _Move(owner, key, "TRANSFER", frm, to, "", amount, False, memo, None))


def pay(s, owner, key, frm, payee, to, amount, memo):
    return _move(s, _Move(owner, key, "PAYMENT", frm, to, payee.id, amount, True, memo, payee))


def withdraw(s, owner, key, frm, amount, memo):
    cash = ledger.system(s, frm.asset, ledger.SYS_CASH)
    return _move(s, _Move(owner, key, "WITHDRAWAL", frm, cash, "", amount, True, memo, None))


def withdraw_crypto(s, owner, key, frm, address, amount):
    from bastion.chain import chain
    real = chain.handles(frm.asset)
    to = ledger.system(s, frm.asset, ledger.SYS_CHAIN_TRANSIT if real else ledger.SYS_CHAIN)
    m = _Move(owner, key, "CRYPTO_OUT", frm, to, address.id, amount, True, "to " + address.address, None)
    if real:
        m.chain_to = address
    return _move(s, m)


def deposit(s, owner, key, to, amount, memo):
    cash = ledger.system(s, to.asset, ledger.SYS_CASH)
    return _move(s, _Move(owner, key, "DEPOSIT", cash, to, "", amount, False, memo, None))


def spend(s, owner, key, card, frm, amount, merchant):
    cash = ledger.system(s, frm.asset, ledger.SYS_CASH)
    m = _Move(owner, key, "CARD", frm, cash, card.id, amount, True, merchant, None)
    m.card = card
    return _move(s, m)


def _move(s, m):
    if m.amount is None or m.amount <= 0:
        raise ids.refused(400, "amount-more-than-zero", "The amount must be more than zero")
    if m.amount > ids.LONG_MAX:
        raise ids.refused(400, "amount-too-large", "That amount is too large")
    m.key = ledger.client_key(m.owner, m.key)
    try:
        out = _move_once(s, m)
        s.flush()  # the unique index answers here, not at the commit
        return out
    except DBAPIError:
        # Two copies of one request, sent together: both found no entry with
        # the key, and the second failed on its unique index when the first
        # committed. Its transaction rolled back whole. Asked again, it finds
        # the first's entry and answers that receipt (Money.move).
        s.rollback()
        if m.key is not None and s.scalars(select(JournalEntry.id).where(
                JournalEntry.idempotency_key == m.key).limit(1)).first() is not None:
            return _move_once(s, m)
        raise


def _move_once(s, m):
    legs = [(m.frm.id, -m.amount), (m.to.id, m.amount)]
    memo = "" if m.memo is None else m.memo
    earlier = s.scalars(select(JournalEntry).where(JournalEntry.idempotency_key == m.key).limit(1)).first()
    if earlier is not None:
        same = ledger.post(s, m.key, m.kind, m.owner, memo, legs)
        first = s.get(Transfer, same.id)
        if first is None or first.owner != m.owner:
            raise ids.refused(422, "idempotency-key-reused",
                              "That Idempotency-Key was already used for a different request")
        return receipt(first)
    if m.outgoing:
        hold_customer(s, m.owner)
        if m.card is not None:
            s.execute(text("UPDATE card SET frozen = frozen WHERE id = :i"), {"i": m.card.id})
            s.expire_all()
            now = s.get(Card, m.card.id)
            if now is None or now.frozen:
                raise ids.refused(409, "card-frozen", "That card is frozen")
            m.card = now
        _check_limits(s, m)
    e = ledger.post(s, m.key, m.kind, m.owner, memo, legs)
    t = Transfer(id=e.id, owner=m.owner, kind=m.kind, from_account=m.frm.id, to_account=m.to.id, via=m.via,
                 asset=m.frm.asset, amount=m.amount, outgoing=1 if m.outgoing else 0, memo=e.memo,
                 created_at=e.created_at)
    s.add(t)
    s.flush()
    if m.chain_to is not None:
        from bastion.chain import chain
        chain.queue(s, e.id, m.owner, m.chain_to, m.amount)
    audit.append(s, m.owner, m.kind, e.id, "%d %s %s -> %s%s" % (m.amount, t.asset, t.from_account, t.to_account,
                                                                 " via " + m.via if m.via else ""))
    return receipt(t)


def _check_limits(s, m):
    a = ledger.asset(s, m.frm.asset)
    if a.kind != "FIAT":
        _check_crypto_limits(s, m, a)
        return
    now = clock.wall()
    value = fiat_value(s, a.code, m.amount)
    if value > _long("bastion.limit.per-transfer"):
        raise ids.refused(409, "more-than-payment-may-move", "That is more than one payment may move")
    sent = saturated_add(value, _fiat_sent_since(s, m.owner, now - DAY))
    sent = saturated_add(sent, _traded_since(s, m.owner, now - DAY))
    if sent > _long("bastion.limit.daily"):
        raise ids.refused(409, "would-pass-limit-day", "That would pass your limit for the day")
    if m.payee is not None and now < m.payee.created_at + cool_off_millis():
        paid = value
        for fiat in ledger.assets(s):
            if fiat.kind == "FIAT":
                through = _through_since(s, m.payee.id, m.payee.created_at, fiat.code)
                if through is not None and through > 0:
                    paid = saturated_add(paid, fiat_value(s, fiat.code, through))
        limit = _long("bastion.payee.cooloff-limit")
        if paid > limit:
            raise ids.refused(409, "new-payee-receive-until-their",
                              "A new payee can receive only {0} until their cooling-off period ends", limit)
    if m.card is not None:
        spent = _through_since(s, m.card.id, now - DAY)
        if (0 if spent is None else spent) + m.amount > m.card.daily_limit:
            raise ids.refused(409, "over-card-daily-limit", "That is over the card's daily limit")


def _check_crypto_limits(s, m, a):
    now = clock.wall()
    value = markets.value(s, a.code, m.amount, "USD")
    if value > _long("bastion.crypto.limit.per-withdrawal"):
        raise ids.refused(409, "more-than-crypto-movement-may", "That is more than one crypto movement may move")
    sent = value
    for coin in ledger.assets(s):
        if coin.kind != "FIAT":
            moved = _sent_since(s, m.owner, coin.code, now - DAY)
            if moved is not None and moved > 0:
                sent = saturated_add(sent, markets.value(s, coin.code, moved, "USD"))
    if sent > _long("bastion.crypto.limit.daily"):
        raise ids.refused(409, "would-pass-crypto-limit-day", "That would pass your crypto limit for the day")


def receipt(t):
    """``ReceiptDto``."""
    return {"entryId": t.id, "kind": t.kind, "fromAccountId": t.from_account, "toAccountId": t.to_account,
            "asset": t.asset, "amount": t.amount, "memo": t.memo, "createdAt": t.created_at}
