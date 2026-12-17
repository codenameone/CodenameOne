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
"""``Markets``: the trading pairs, their index prices, and the value of an
amount of one asset in another at the index price (rounded up)."""
from sqlalchemy import select, text

from bastion import config, ids
from bastion.domain import Market
from bastion.ledger import ledger

DEFAULTS = "BTC-USD:BTC:USD:1000:6000000,ETH-USD:ETH:USD:100000:300000"


def seed(s):
    configured = (config.get("bastion.markets") or "").strip() or DEFAULTS
    for one in configured.split(","):
        f = one.strip().split(":")
        if len(f) != 5:
            raise ValueError("bastion.markets: '" + one + "' is not id:base:quote:lot:indexPrice")
        create(s, f[0], f[1], f[2], int(f[3]), int(f[4]))
    s.commit()


def create(s, market_id, base, quote, lot, index):
    if s.get(Market, market_id) is not None:
        return
    if lot <= 0 or index <= 0:
        raise ValueError("bastion.markets: " + market_id + " needs a positive lot and price")
    ledger.asset(s, base)
    ledger.asset(s, quote)
    s.add(Market(id=market_id, base=base, quote=quote, lot=lot, index_price=index, last_price=0, seq=0))
    s.flush()


def find(s, market_id):
    return None if market_id is None else s.get(Market, market_id)


def get(s, market_id):
    m = find(s, market_id)
    if m is None:
        raise ids.refused(404, "no-such-market", "No such market")
    return m


def all_markets(s):
    return list(s.scalars(select(Market).order_by(Market.id)))


def index(s, market_id, price):
    if price > 0:
        s.execute(text("UPDATE market SET index_price = :p WHERE id = :i"), {"p": price, "i": market_id})
        s.expire_all()


def _pairs(s, asset, quote):
    return list(s.scalars(select(Market).where(Market.base == asset).where(Market.quote == quote)
                          .order_by(Market.id)))


def has_price(s, asset, quote):
    return asset == quote or len(_pairs(s, asset, quote)) > 0


def scale(a):
    return 10 ** a.decimals


def ceil_div(a, b):
    q = abs(a) // abs(b) * (1 if (a >= 0) == (b > 0) else -1)
    return q if q * b == a else q + 1


def value(s, asset, amount, quote):
    if asset == quote or amount == 0:
        return amount
    found = _pairs(s, asset, quote)
    if not found:
        raise ids.refused(409, "there-no-price", "There is no price for {0}", asset)
    m = found[0]
    for other in found:
        if len(other.id) < len(m.id):
            m = other
    product = m.index_price * amount
    if product > ids.LONG_MAX or product < ids.LONG_MIN:
        return ids.LONG_MAX
    return ceil_div(product, scale(ledger.asset(s, asset)))
