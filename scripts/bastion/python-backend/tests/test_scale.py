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
"""``ScaleTest``: the order book costs what it shows, not what the market
holds. Ten times the open orders leaves its statements where they were and
the rows they return no higher.

The Java test counts statements and returned rows with a tracing probe;
here the statements are counted on the engine, and the rows are the rows
the two depth queries return (``depth`` maps each to one level, one for
one)."""
from sqlalchemy import delete, event, insert, select

import api
from bastion import db, ids
from bastion.domain import Market, TradeOrder
from bastion.exchange import exchange
from bastion.exchange.exchange_endpoint import depth
from bastion.ledger import ledger

MARKET = "TS-USD"
PRICE = 6000000
QTY = 100000


def measure(check):
    """What ``check``'s read of the book cost: ``(statements, rows)``."""
    statements = [0]

    def count(*args):
        statements[0] += 1

    def read(s):
        bids = depth(s, MARKET, exchange.BUY)
        asks = depth(s, MARKET, exchange.SELL)
        check(bids)
        return len(bids) + len(asks)
    engine = db.engine()
    event.listen(engine, "before_cursor_execute", count)
    try:
        rows = api.tx(read)
    finally:
        event.remove(engine, "before_cursor_execute", count)
    return statements[0], rows


def seed(template, tag, count):
    """``count`` copies of the real order, open, each a level lower."""
    rows = []
    for i in range(1, count + 1):
        r = dict(template)
        r["id"] = r["client_key"] = "sc%s%d" % (tag, i)
        r["price"] = template["price"] - (0 if tag == "a" else 1000) - i
        rows.append(r)
    api.tx(lambda s: s.execute(insert(TradeOrder), rows))


def test_book_does_not_grow_with_open_orders():
    # A market of this test's own, copied from a configured one, so no
    # other test's book sees the seeded orders.
    def market(s):
        m = s.get(Market, "T1-USD")
        s.add(Market(id=MARKET, base=m.base, quote=m.quote, lot=m.lot, index_price=m.index_price,
                     last_price=m.last_price, seq=0))
    api.tx(market)
    owner = "scale-" + ids.next_id()[:12] + "@bastion.example"

    def fund(s):
        usd = ledger.open_account(s, owner, "USD", ledger.CHECKING, "c")
        cash = ledger.system(s, "USD", ledger.SYS_CASH)
        ledger.post(s, ids.next_id(), "DEPOSIT", owner, "", [(cash.id, -100000), (usd.id, 100000)])
    api.tx(fund)
    order = api.tx(lambda s: exchange.place(s, owner, ids.next_id(), {
        "market": MARKET, "side": exchange.BUY, "type": exchange.LIMIT, "price": PRICE, "quantity": QTY,
        "budget": 0}))["id"]
    try:
        template = api.tx(lambda s: dict(s.execute(select(TradeOrder.__table__).where(
            TradeOrder.id == order)).mappings().one()))
        seed(template, "a", 200)

        def twenty(bids):
            assert len(bids) == 20
        first = measure(twenty)
        assert first[0] > 0, "the probe saw no statements"
        seed(template, "b", 2000)

        def best_first(bids):
            assert len(bids) == 20
            assert bids[0]["price"] == PRICE
        again = measure(best_first)
        assert again[0] == first[0]
        assert again[1] <= first[1], "%d rows, was %d" % (again[1], first[1])
    finally:
        # Cancelling releases the real order's hold through the ledger, so
        # the books still balance once the seeds are gone.
        api.tx(lambda s: exchange.cancel(s, owner, order))
        api.tx(lambda s: s.execute(delete(TradeOrder).where(TradeOrder.id.like("sc%"))))
