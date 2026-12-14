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
"""``Exchange``: limit and market orders matched against the book, price
then time, each fill settled as one journal entry.

An order first moves what it could spend into the customer's HOLD account;
fills pay out of that hold and whatever is left goes back when the order
finishes. A market's row is held (a no-op update) for the whole placement,
so orders in one market match one at a time. Prices are minor units of
the quote per whole unit of the base; a limit price must lie within the
collar around the index price. The taker pays the fee, rounded up.
"""
from sqlalchemy.exc import DBAPIError
from sqlalchemy import func, select, text

from bastion import clock, config, ids
from bastion.audit import audit
from bastion.domain import Trade, TradeOrder
from bastion.exchange import markets
from bastion.ledger import ledger
from bastion.money import money

BUY = "BUY"
SELL = "SELL"
LIMIT = "LIMIT"
MARKET = "MARKET"
OPEN = "OPEN"
FILLED = "FILLED"
CANCELLED = "CANCELLED"
MAX_LOTS = 1000000000


def _fee_bps():
    v = int(str(config.get("bastion.exchange.taker-fee-bps")).strip())
    if v < 0 or v >= 10000:
        raise ValueError("bastion.exchange.taker-fee-bps must be 0 to 9999")
    return v


def _collar_bps():
    v = int(str(config.get("bastion.exchange.collar-bps")).strip())
    if v <= 0 or v >= 10000:
        raise ValueError("bastion.exchange.collar-bps must be 1 to 9999")
    return v


def _exact(a, b):
    r = a * b
    if r > ids.LONG_MAX or r < ids.LONG_MIN:
        raise ids.refused(400, "order-too-large", "That order is too large")
    return r


def fee(quote):
    return markets.ceil_div(ids.checked(quote * _fee_bps()), 10000)


def _band(m):
    return ids.checked(m.index_price * _collar_bps()) // 10000


def low(m):
    return max(1, m.index_price - _band(m))


def high(m):
    return ids.checked(m.index_price + _band(m))


def dto(o):
    """``OrderDto``."""
    return {"id": o.id, "market": o.market, "side": o.side, "type": o.type, "price": o.price,
            "quantity": o.quantity, "budget": o.budget, "filled": o.filled, "settled": o.settled, "fee": o.fee,
            "status": o.status, "createdAt": o.created_at}


def _lock(s, market_id):
    if market_id is None or s.execute(text("UPDATE market SET seq = seq WHERE id = :i"),
                                      {"i": market_id}).rowcount != 1:
        raise ids.refused(404, "no-such-market", "No such market")
    s.expire_all()
    return markets.get(s, market_id)


def _first(s, owner, asset, kind):
    for a in ledger.accounts_of(s, owner):
        if a.asset == asset and a.kind == kind:
            return a
    return None


def _funding(s, owner, asset, fiat_side):
    found = _first(s, owner, asset, ledger.CHECKING if fiat_side else ledger.WALLET)
    if found is None:
        if fiat_side:
            raise ids.refused(409, "open-checking-first", "Open a {0} checking account first", asset)
        raise ids.refused(409, "open-wallet-first", "Open a {0} wallet first", asset)
    return found


def _ensure(s, owner, asset, kind):
    found = _first(s, owner, asset, kind)
    return found if found is not None else ledger.open_account(s, owner, asset, kind, kind)


def _by_key(s, owner, key):
    return s.scalars(select(TradeOrder).where(TradeOrder.owner == owner).where(TradeOrder.client_key == key)
                     .limit(1)).first()


def place(s, owner, key, r, limited=False):
    """``r`` is the ``NewOrderDto`` as a dict with every number filled in
    (0 when absent)."""
    if key is None or len(key) < 16 or len(key) > 80:
        raise ids.refused(400, "send-idempotency-key-16-80", "Send an Idempotency-Key of 16 to 80 characters")
    if r is None:
        raise ids.refused(400, "send-order", "Send the order")
    try:
        out = _place_once(s, owner, key, r, limited)
        s.flush()  # the unique index answers here, not at the commit
        return out
    except DBAPIError:
        # Two copies of one order at once: the second lost on the (owner,
        # client_key) index and rolled back whole. Asked again it finds the
        # first (Exchange.place).
        s.rollback()
        if _by_key(s, owner, key) is not None:
            return _place_once(s, owner, key, r, limited)
        raise


def _place_once(s, owner, key, r, limited):
    earlier = _by_key(s, owner, key)
    if earlier is not None:
        if earlier.market != r["market"] or earlier.side != r["side"] or earlier.type != r["type"] \
                or earlier.price != r["price"] or earlier.quantity != r["quantity"] \
                or earlier.budget != r["budget"]:
            raise ids.refused(422, "idempotency-key-reused-order",
                              "That Idempotency-Key was already used for a different order")
        return dto(earlier)
    m = _lock(s, r["market"])
    buy = r["side"] == BUY
    if not buy and r["side"] != SELL:
        raise ids.refused(400, "order-buy-sell", "An order is a BUY or a SELL")
    limit = r["type"] == LIMIT
    if not limit and r["type"] != MARKET:
        raise ids.refused(400, "order-limit-market", "An order is LIMIT or MARKET")
    base = ledger.asset(s, m.base)
    scale = markets.scale(base)
    price = r["price"]
    quantity = r["quantity"]
    budget = r["budget"]
    if limit or not buy:
        if quantity <= 0 or quantity % m.lot != 0 or quantity // m.lot > MAX_LOTS:
            raise ids.refused(400, "quantity-whole-number-unit-lots",
                              "The quantity must be a whole number of {0}-unit lots", m.lot)
        if limit and price <= 0:
            raise ids.refused(400, "limit-order-needs-price", "A limit order needs a price")
        if limit and (price < low(m) or price > high(m)):
            raise ids.refused(400, "price-outside-collar", "The price must be within {0}% of the index price",
                              _collar_bps() // 100)
        if not limit and (price != 0 or budget != 0):
            raise ids.refused(400, "market-sell-names-quantity", "A market sell names only a quantity")
        if limit and budget != 0:
            raise ids.refused(400, "limit-order-names-no-budget", "A limit order names no budget")
        if buy:
            most = markets.ceil_div(_exact(price, quantity), scale)
            held = ids.checked(most + fee(most))
        else:
            held = quantity
    else:
        if budget <= 0 or price != 0 or quantity != 0:
            raise ids.refused(400, "market-buy-names-budget", "A market buy names only a budget")
        held = budget
    if limited:
        money.hold_customer(s, owner)
        money.check_trade(s, owner, money.usd_value(s, m.quote, held) if buy else money.usd_value(s, m.base, held),
                          _open_value(s, owner))
    now = clock.wall()
    s.execute(text("UPDATE market SET seq = seq + 1 WHERE id = :i"), {"i": m.id})
    o = TradeOrder(id=ids.next_id(), owner=owner, market=m.id, side=r["side"], type=r["type"], price=price,
                   quantity=quantity, budget=budget, filled=0, notional=0, settled=0, fee=0, held=held,
                   status=OPEN, seq=m.seq + 1, client_key=key, created_at=now, updated_at=now)
    s.add(o)
    s.flush()
    asset = m.quote if buy else m.base
    source = _funding(s, owner, asset, buy)
    hold = _ensure(s, owner, asset, ledger.HOLD)
    ledger.post(s, "hold:" + o.id, "ORDER_HOLD", owner, o.market + " " + o.side,
                [(source.id, -held), (hold.id, held)])
    events = [(owner, "ORDER_PLACED", o.id, "%s %s %s %d @ %d%s held %d" % (
        m.id, o.type, o.side, o.quantity, o.price, " budget %d" % o.budget if o.budget > 0 else "", held))]
    _match(s, m, base, o, events)
    if not limit or o.filled == o.quantity:
        _finish(s, m, o, events)
    o.updated_at = clock.wall()
    s.flush()
    _record(s, events)
    return dto(o)


def cancel(s, owner, order_id):
    row = None if order_id is None else s.execute(
        select(TradeOrder.market).where(TradeOrder.id == order_id).where(TradeOrder.owner == owner)).first()
    if row is None:
        raise ids.refused(404, "no-such-order", "No such order")
    m = _lock(s, row[0])
    o = s.get(TradeOrder, order_id)
    if o.status != OPEN:
        raise ids.refused(409, "order-already-status", "That order is already {0}", o.status)
    events = []
    _finish(s, m, o, events)
    o.updated_at = clock.wall()
    s.flush()
    _record(s, events)
    return dto(o)


def order(s, order_id):
    return None if order_id is None else s.get(TradeOrder, order_id)


def open_orders(s, owner):
    return list(s.scalars(select(TradeOrder).where(TradeOrder.owner == owner).where(TradeOrder.status == OPEN)
                          .order_by(TradeOrder.created_at.desc(), TradeOrder.id.desc())))


def held(s, owner, side):
    v = s.execute(select(func.sum(TradeOrder.held)).where(TradeOrder.owner == owner)
                  .where(TradeOrder.status == OPEN).where(TradeOrder.side == side)).scalar()
    return 0 if v is None else int(v)


def _match(s, m, base, taker, events):
    buy = taker.side == BUY
    limit = taker.type == LIMIT
    if buy:
        bound = taker.price if limit else high(m)
        book = list(s.scalars(select(TradeOrder).where(TradeOrder.market == m.id).where(TradeOrder.side == SELL)
                              .where(TradeOrder.status == OPEN).where(TradeOrder.price <= bound)
                              .order_by(TradeOrder.price, TradeOrder.seq)))
    else:
        bound = taker.price if limit else low(m)
        book = list(s.scalars(select(TradeOrder).where(TradeOrder.market == m.id).where(TradeOrder.side == BUY)
                              .where(TradeOrder.status == OPEN).where(TradeOrder.price >= bound)
                              .order_by(TradeOrder.price.desc(), TradeOrder.seq)))
    scale = markets.scale(base)
    for resting in book:
        if taker.quantity > 0 and taker.filled == taker.quantity:
            break
        if resting.owner == taker.owner:
            events.append((resting.owner, "SELF_TRADE_PREVENTED", resting.id, "cancelled by " + taker.id))
            _finish(s, m, resting, events)
            resting.updated_at = clock.wall()
            s.flush()
            continue
        available = resting.quantity - resting.filled
        if taker.quantity > 0:
            quantity = min(available, taker.quantity - taker.filled)
        else:
            quantity = _affordable(taker, resting.price, available, m.lot, scale)
            if quantity == 0:
                break
        buy_order = taker if buy else resting
        sell_order = resting if buy else taker
        _trade(s, m, scale, buy_order, sell_order, resting.price, quantity, taker, events)
        if resting.filled == resting.quantity:
            _finish(s, m, resting, events)
        resting.updated_at = clock.wall()
        s.flush()


def _affordable(o, price, available, lot, scale):
    lo = 0
    hi = available // lot
    while lo < hi:
        mid = lo + (hi - lo + 1) // 2
        if _cost(o, price, mid * lot, scale) <= o.budget:
            lo = mid
        else:
            hi = mid - 1
    return lo * lot


def _cost(o, price, quantity, scale):
    product = price * quantity
    if product > ids.LONG_MAX:
        return ids.LONG_MAX
    total = o.notional + product
    if total > ids.LONG_MAX:
        return ids.LONG_MAX
    quote = markets.ceil_div(total, scale)
    f = quote * _fee_bps()
    if f > ids.LONG_MAX:
        return ids.LONG_MAX
    out = quote + markets.ceil_div(f, 10000)
    return ids.LONG_MAX if out > ids.LONG_MAX else out


def _trade(s, m, scale, buy, sell, price, quantity, taker, events):
    product = _exact(price, quantity)
    buy_notional = ids.checked(buy.notional + product)
    sell_notional = ids.checked(sell.notional + product)
    paid_total = markets.ceil_div(buy_notional, scale)
    got_total = sell_notional // scale
    paid = paid_total - buy.settled
    got = got_total - sell.settled
    buyer_takes = taker is buy
    fee_now = fee(paid_total if buyer_takes else got_total) - taker.fee
    buyer_out = paid + (fee_now if buyer_takes else 0)
    seller_in = got - (0 if buyer_takes else fee_now)
    to_fees = buyer_out - seller_in
    buyer_hold = _ensure(s, buy.owner, m.quote, ledger.HOLD)
    seller_hold = _ensure(s, sell.owner, m.base, ledger.HOLD)
    seller_cash = _ensure(s, sell.owner, m.quote, ledger.CHECKING)
    buyer_wallet = _ensure(s, buy.owner, m.base, ledger.WALLET)
    fees = ledger.system(s, m.quote, ledger.SYS_FEES)
    sums = {}
    for account_id, amount in ((buyer_hold.id, -buyer_out), (seller_cash.id, seller_in), (fees.id, to_fees),
                               (seller_hold.id, -quantity), (buyer_wallet.id, quantity)):
        sums[account_id] = ids.checked(sums.get(account_id, 0) + amount)
    legs = [(k, v) for k, v in sums.items() if v != 0]
    trade_id = ids.next_id()
    entry = ledger.post(s, "trade:" + trade_id, "TRADE", taker.owner, "%s %d @ %d" % (m.id, quantity, price),
                        legs).id
    buy.filled += quantity
    buy.notional = buy_notional
    buy.settled = paid_total
    buy.held -= buyer_out
    sell.filled += quantity
    sell.notional = sell_notional
    sell.settled = got_total
    sell.held -= quantity
    taker.fee += fee_now
    if buy.held < 0 or sell.held < 0:
        raise RuntimeError("An order spent more than it held")
    s.add(Trade(id=trade_id, market=m.id, buy_order=buy.id, sell_order=sell.id, buyer=buy.owner,
                seller=sell.owner, taker_side=taker.side, price=price, quantity=quantity, buyer_paid=buyer_out,
                seller_got=seller_in, fee=fee_now, entry_id=entry, created_at=clock.wall()))
    s.flush()
    s.execute(text("UPDATE market SET last_price = :p WHERE id = :i"), {"p": price, "i": m.id})
    detail = "%s %d @ %d buy %s sell %s fee %d" % (m.id, quantity, price, buy.id, sell.id, fee_now)
    events.append((buy.owner, "TRADE", trade_id, detail))
    events.append((sell.owner, "TRADE", trade_id, detail))


def _finish(s, m, o, events):
    buy = o.side == BUY
    complete = o.filled == o.quantity if o.quantity > 0 else o.filled > 0
    cancelled = o.status == OPEN and o.type == LIMIT and not complete
    if o.held > 0:
        asset = m.quote if buy else m.base
        hold = _ensure(s, o.owner, asset, ledger.HOLD)
        back = _funding(s, o.owner, asset, buy)
        ledger.post(s, "release:" + o.id, "ORDER_RELEASE", o.owner, o.market, [(hold.id, -o.held), (back.id, o.held)])
        o.held = 0
    o.status = FILLED if complete else CANCELLED
    if cancelled or (not complete and o.type == MARKET):
        events.append((o.owner, "ORDER_CANCELLED", o.id, "%s filled %d of %d" % (o.market, o.filled, o.quantity)))


def _open_value(s, owner):
    total = 0
    for o in open_orders(s, owner):
        om = markets.get(s, o.market)
        v = money.usd_value(s, om.quote if o.side == BUY else om.base, o.held)
        total = money.saturated_add(total, v)
    return total


def _record(s, events):
    for e in events:
        audit.append(s, e[0], e[1], e[2], e[3])
