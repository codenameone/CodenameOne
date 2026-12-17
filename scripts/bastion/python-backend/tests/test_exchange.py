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
"""``ExchangeTest``: the matching engine -- holds, fills, fees, priority,
the price collar, retries, and an order storm that leaves the books
balanced. Every market here is one of the test profile's own."""
import threading

import pytest

import api
from bastion import ids
from bastion.account.demo import JavaRandom
from bastion.audit import audit
from bastion.exchange import exchange, markets
from bastion.exchange.exchange_endpoint import depth
from bastion.ledger import ledger
from bastion.web import Status

PRICE = 6000000
QTY = 100000
LONG_MAX = (1 << 63) - 1

owners = []


def key():
    return ids.next_id()


def fund(account_id, owner, asset, amount):
    def run(s):
        cash = ledger.system(s, asset, ledger.SYS_CASH)
        ledger.post(s, key(), "DEPOSIT", owner, "", [(cash.id, -amount), (account_id, amount)])
    api.tx(run)


def trader(cents, sats):
    owner = "x-" + key()[:12] + "@bastion.example"
    owners.append(owner)
    usd, btc = api.tx(lambda s: (ledger.open_account(s, owner, "USD", ledger.CHECKING, "c").id,
                                 ledger.open_account(s, owner, "BTC", ledger.WALLET, "w").id))
    if cents > 0:
        fund(usd, owner, "USD", cents)
    if sats > 0:
        fund(btc, owner, "BTC", sats)
    return owner


def balance(owner, asset, kind):
    def run(s):
        for a in ledger.accounts_of(s, owner):
            if a.asset == asset and a.kind == kind:
                return a.balance
        return 0
    return api.tx(run)


def order(market, side, kind, price, qty, budget):
    return {"market": market, "side": side, "type": kind, "price": price, "quantity": qty, "budget": budget}


def place(owner, k, r):
    return api.tx(lambda s: exchange.place(s, owner, k, r))


def limit(owner, market, side, price, qty):
    return place(owner, key(), order(market, side, exchange.LIMIT, price, qty, 0))


def market_buy(owner, market, budget):
    return place(owner, key(), order(market, exchange.BUY, exchange.MARKET, 0, 0, budget))


def stored(o):
    return api.tx(lambda s: exchange.dto(exchange.order(s, o["id"])))


def status(o):
    return stored(o)["status"]


def asks(market):
    return api.tx(lambda s: depth(s, market, exchange.SELL))


def books_balance():
    everyone = list(owners) + [ledger.BANK]
    assert api.tx(lambda s: ledger.verify(s, everyone)) == []
    assert api.tx(audit.verify) == []
    for owner in everyone:
        assert api.tx(lambda s: exchange.held(s, owner, exchange.BUY)) == balance(owner, "USD", ledger.HOLD), \
            owner + " USD hold"
        assert api.tx(lambda s: exchange.held(s, owner, exchange.SELL)) == balance(owner, "BTC", ledger.HOLD), \
            owner + " BTC hold"


def refused(code, call):
    with pytest.raises(Status) as answered:
        call()
    assert answered.value.code == code, answered.value.reason


@pytest.fixture(autouse=True)
def _owners():
    del owners[:]
    yield


def test_a_limit_price_outside_the_collar_is_refused():
    buyer = trader(10000000, 0)
    refused(400, lambda: limit(buyer, "T10-USD", exchange.BUY, 6600001, QTY))
    refused(400, lambda: limit(buyer, "T10-USD", exchange.SELL, 5399999, QTY))
    assert status(limit(buyer, "T10-USD", exchange.BUY, 6600000, QTY)) == exchange.OPEN
    books_balance()


def test_a_market_order_stops_at_the_collar():
    seller = trader(0, 2 * QTY)
    buyer = trader(10000000, 0)
    near = limit(seller, "T11-USD", exchange.SELL, 6000000, QTY)
    far = limit(seller, "T11-USD", exchange.SELL, 6500000, QTY)
    api.tx(lambda s: markets.index(s, "T11-USD", 5800000))
    try:
        buy = market_buy(buyer, "T11-USD", 5000000)
        assert buy["filled"] == QTY, "only the ask inside the collar"
        assert status(near) == exchange.FILLED
        assert status(far) == exchange.OPEN
    finally:
        api.tx(lambda s: markets.index(s, "T11-USD", 6000000))
    books_balance()


def test_a_limit_order_rests_then_fills():
    seller = trader(0, QTY)
    buyer = trader(100000, 0)
    ask = limit(seller, "T1-USD", exchange.SELL, PRICE, QTY)
    assert ask["status"] == exchange.OPEN
    assert balance(seller, "BTC", ledger.WALLET) == 0
    assert balance(seller, "BTC", ledger.HOLD) == QTY
    book = asks("T1-USD")
    assert len(book) == 1
    assert book[0]["quantity"] == QTY
    bid = limit(buyer, "T1-USD", exchange.BUY, PRICE, QTY)
    assert bid["status"] == exchange.FILLED
    assert status(ask) == exchange.FILLED
    assert balance(buyer, "USD", ledger.CHECKING) == 100000 - 6000 - 12
    assert balance(buyer, "BTC", ledger.WALLET) == QTY
    assert balance(seller, "USD", ledger.CHECKING) == 6000
    assert balance(seller, "BTC", ledger.HOLD) == 0
    assert balance(buyer, "USD", ledger.HOLD) == 0
    assert asks("T1-USD") == []
    books_balance()


def test_a_partial_fill_leaves_the_rest_resting():
    seller = trader(0, 3 * QTY)
    buyer = trader(100000, 0)
    ask = limit(seller, "T2-USD", exchange.SELL, PRICE, 3 * QTY)
    bid = limit(buyer, "T2-USD", exchange.BUY, 6100000, QTY)
    assert bid["status"] == exchange.FILLED
    assert balance(buyer, "USD", ledger.CHECKING) == 100000 - 6012
    assert balance(buyer, "USD", ledger.HOLD) == 0
    assert status(ask) == exchange.OPEN
    assert stored(ask)["filled"] == QTY
    assert balance(seller, "BTC", ledger.HOLD) == 2 * QTY
    assert asks("T2-USD")[0]["quantity"] == 2 * QTY
    books_balance()


def test_price_then_time_priority():
    first = trader(0, QTY)
    second = trader(0, QTY)
    better = trader(0, QTY)
    buyer = trader(100000, 0)
    a = limit(first, "T3-USD", exchange.SELL, PRICE, QTY)
    b = limit(second, "T3-USD", exchange.SELL, PRICE, QTY)
    c = limit(better, "T3-USD", exchange.SELL, PRICE - 10000, QTY)
    limit(buyer, "T3-USD", exchange.BUY, PRICE, 2 * QTY)
    assert status(c) == exchange.FILLED
    assert status(a) == exchange.FILLED
    assert status(b) == exchange.OPEN
    assert stored(b)["filled"] == 0
    assert balance(better, "USD", ledger.CHECKING) == 5990
    books_balance()


def test_cancelling_releases_the_hold():
    buyer = trader(100000, 0)
    bid = limit(buyer, "T4-USD", exchange.BUY, 5500000, QTY)
    assert balance(buyer, "USD", ledger.HOLD) == 5511
    assert balance(buyer, "USD", ledger.CHECKING) == 100000 - 5511
    stranger = trader(0, 0)
    refused(404, lambda: api.tx(lambda s: exchange.cancel(s, stranger, bid["id"])))
    cancelled = api.tx(lambda s: exchange.cancel(s, buyer, bid["id"]))
    assert cancelled["status"] == exchange.CANCELLED
    assert balance(buyer, "USD", ledger.CHECKING) == 100000
    assert balance(buyer, "USD", ledger.HOLD) == 0
    refused(409, lambda: api.tx(lambda s: exchange.cancel(s, buyer, bid["id"])))
    books_balance()


def test_a_market_buy_leaves_no_hold():
    seller = trader(0, 2 * QTY)
    buyer = trader(100000, 0)
    limit(seller, "T5-USD", exchange.SELL, PRICE, QTY)
    limit(seller, "T5-USD", exchange.SELL, 6100000, QTY)
    buy = market_buy(buyer, "T5-USD", 10000)
    assert buy["status"] == exchange.FILLED
    assert balance(buyer, "USD", ledger.HOLD) == 0
    spent = 100000 - balance(buyer, "USD", ledger.CHECKING)
    bought = balance(buyer, "BTC", ledger.WALLET)
    assert 9900 < spent <= 10000, "spent %d" % spent
    assert QTY < bought < 2 * QTY and bought % 1000 == 0, "bought %d" % bought
    late = trader(50000, 0)
    market_buy(late, "T5-USD", 40000)
    assert balance(late, "USD", ledger.HOLD) == 0
    assert asks("T5-USD") == []
    last = trader(50000, 0)
    none = market_buy(last, "T5-USD", 40000)
    assert balance(last, "USD", ledger.CHECKING) == 50000
    assert balance(last, "USD", ledger.HOLD) == 0
    assert none["status"] == exchange.CANCELLED
    books_balance()


def test_an_order_never_trades_with_its_owner():
    a = trader(100000, QTY)
    ask = limit(a, "T6-USD", exchange.SELL, PRICE, QTY)
    bid = limit(a, "T6-USD", exchange.BUY, PRICE, QTY)
    assert status(ask) == exchange.CANCELLED
    assert bid["status"] == exchange.OPEN
    assert bid["filled"] == 0
    assert balance(a, "BTC", ledger.WALLET) == QTY
    assert asks("T6-USD") == []
    books_balance()


def test_an_order_needs_the_funds():
    poor = trader(1000, 500)
    refused(409, lambda: limit(poor, "T7-USD", exchange.BUY, PRICE, QTY))
    refused(409, lambda: limit(poor, "T7-USD", exchange.SELL, PRICE, 1000))
    refused(400, lambda: limit(poor, "T7-USD", exchange.SELL, PRICE, 1500))
    refused(400, lambda: limit(poor, "T7-USD", exchange.BUY, LONG_MAX // 2, 1000000))
    assert balance(poor, "USD", ledger.CHECKING) == 1000
    assert balance(poor, "BTC", ledger.WALLET) == 500
    assert api.tx(lambda s: exchange.open_orders(s, poor)) == []
    books_balance()


def test_a_retried_order_is_placed_once():
    buyer = trader(100000, 0)
    k = key()
    r = order("T8-USD", exchange.BUY, exchange.LIMIT, 5500000, QTY, 0)
    first = place(buyer, k, r)
    again = place(buyer, k, r)
    assert first["id"] == again["id"]
    assert balance(buyer, "USD", ledger.HOLD) == 5511
    refused(422, lambda: place(buyer, k, order("T8-USD", exchange.BUY, exchange.LIMIT, 5500000, 2 * QTY, 0)))
    books_balance()


def test_a_taker_sellers_fee_never_exceeds_the_proceeds():
    buyer = trader(100000, 0)
    seller = trader(0, 6 * 1000)
    for price in (100000, 100000, 95000, 95000, 95000, 95000):
        limit(buyer, "T9-USD", exchange.BUY, price, 1000)
    sell = limit(seller, "T9-USD", exchange.SELL, 95000, 6 * 1000)
    assert sell["status"] == exchange.FILLED
    assert balance(seller, "USD", ledger.CHECKING) == 4
    assert stored(sell)["fee"] <= 5
    books_balance()


def test_the_books_balance_after_an_order_storm():
    traders = [trader(5000000, 5000000) for _ in range(6)]
    unexpected = []
    placed = []
    lock = threading.Lock()

    def storm(seed):
        def run():
            r = JavaRandom(seed)
            mine = []
            for _ in range(25):
                owner = traders[r.next_int(len(traders))]
                try:
                    if mine and r.next_int(4) == 0:
                        oid = mine.pop(r.next_int(len(mine)))
                        api.tx(lambda s: exchange.cancel(s, exchange.order(s, oid).owner, oid))
                        continue
                    buy = r.next_boolean()
                    side = exchange.BUY if buy else exchange.SELL
                    qty = (1 + r.next_int(50)) * 1000
                    if r.next_int(5) == 0:
                        o = place(owner, key(), order("STORM-USD", side, exchange.MARKET, 0, 0 if buy else qty,
                                                      1000 + r.next_int(5000) if buy else 0))
                    else:
                        price = PRICE + (r.next_int(21) - 10) * 1000 + r.next_int(7)
                        o = limit(owner, "STORM-USD", side, price, qty)
                    with lock:
                        placed.append(1)
                    if o["status"] == exchange.OPEN:
                        mine.append(o["id"])
                except Status as answered:
                    if answered.code != 409:
                        unexpected.append(answered)
                except Exception as busy:  # noqa: BLE001 - a busy database is the one other answer
                    t = str(busy)
                    if "busy" not in t and "locked" not in t and "BUSY" not in t and "LOCKED" not in t \
                            and "deadlock" not in t.lower() and "serializ" not in t.lower():
                        unexpected.append(busy)
        return run
    api.together([storm(1000 + t) for t in range(8)])
    assert not unexpected, "unexpected: %r" % unexpected[0]
    assert len(placed) > 50, "%d orders placed" % len(placed)
    books_balance()
