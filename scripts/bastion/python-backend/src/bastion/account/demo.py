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
"""``DemoAccounts``, ``DemoHistory`` and ``MarketMaker``: the people,
the six weeks of activity and the resting quotes a development server
starts with.

The history is drawn from ``java.util.Random`` with the Java server's
seed, reimplemented here bit for bit, so a fresh database holds the same
entries whichever server seeded it.
"""
from sqlalchemy import select, text

from bastion import clock, config, ids, security
from bastion.account import accounts
from bastion.books import books
from bastion.chain import chain
from bastion.domain import TradeOrder
from bastion.exchange import exchange, markets
from bastion.ledger import ledger
from bastion.mfa import Totp
from bastion.web import Status

CUSTOMER = "customer@bastion.example"
SECOND_CUSTOMER = "customer2@bastion.example"
ADMIN = "admin@bastion.example"
SECOND_ADMIN = "admin2@bastion.example"
AUDITOR = "auditor@bastion.example"
PASSWORD = "bastion-demo-password"
STAFF_TOTP_SECRET = "BASTIONDEMOSTAFFAUTHENTICATOR234"

DAY = books.DAY
HOUR = 3600000
MERCHANTS = ("Corner Grocer", "Metro Transit", "Blue Bottle Coffee", "City Power & Light", "Northside Pharmacy",
             "Bookshop Annex", "Harbor Fuel", "Lantern Bistro", "Streamly Subscription", "Hardware Depot")
DESKS = ("@desk-north", "@desk-south")
MAKER = "@market-maker"
LEVELS = 5
_MASK = (1 << 48) - 1


def jdiv(a, b):
    """Java's long division, which truncates toward zero."""
    q = abs(a) // abs(b)
    return q if (a < 0) == (b < 0) else -q


class JavaRandom:
    """``java.util.Random``: the 48-bit linear congruential generator."""

    def __init__(self, seed):
        self.seed = (seed ^ 0x5DEECE66D) & _MASK

    def _next(self, bits):
        self.seed = (self.seed * 0x5DEECE66D + 0xB) & _MASK
        v = self.seed >> (48 - bits)
        return v - (1 << bits) if v >= 1 << (bits - 1) else v

    def next_int(self, bound):
        if bound & -bound == bound:
            return (bound * (self._next(31) & 0x7fffffff)) >> 31
        while True:
            bits = self._next(31) & 0x7fffffff
            val = bits % bound
            if bits - val + (bound - 1) < (1 << 31):
                return val

    def next_boolean(self):
        return self._next(1) != 0


def history_days():
    return int(str(config.get("bastion.demo.history-days")).strip())


def start(days):
    return books.day(clock.wall()) - days * DAY + 9 * HOUR


# -- DemoAccounts

def seed(s):
    admin_email = (config.get("bastion.admin.email") or "").strip()
    admin_password = config.get("bastion.admin.password") or ""
    if admin_email and admin_password:
        username = accounts.email(admin_email)
        accounts.check_password(username, admin_password)
        _staff(s, username, admin_password, ids.ADMIN, "Administrator")
    if not config.is_development():
        s.commit()
        return
    _staff(s, ADMIN, PASSWORD, ids.ADMIN, "Administrator")
    _staff(s, SECOND_ADMIN, PASSWORD, ids.ADMIN, "Second Administrator")
    _staff(s, AUDITOR, PASSWORD, ids.AUDITOR, "Internal Auditor")
    for who in (ADMIN, SECOND_ADMIN, AUDITOR):
        if Totp.secret(s, who) is None:
            Totp.confirm_directly(s, who, STAFF_TOTP_SECRET)
    days = history_days()
    fresh = not security.user_exists(s, CUSTOMER)
    opened = start(days) - HOUR
    _customer(s, CUSTOMER, "Riley Customer", 250000, opened)
    _customer(s, SECOND_CUSTOMER, "Robin Customer", 120000, opened)
    if fresh and days > 0:
        History(s).seed(days, CUSTOMER, SECOND_CUSTOMER)
        if days > 35 and ledger.closed_through(s) == 0:
            books.close(s, ledger.BANK, start(days) + 28 * DAY - 9 * HOUR - 1)
    s.commit()


def _staff(s, username, password, role, name):
    if security.user_exists(s, username):
        return
    accounts.create(s, username, password, name, role, clock.wall())


def _customer(s, username, name, cents, at):
    if security.user_exists(s, username):
        return
    accounts.create(s, username, PASSWORD, name, ids.CUSTOMER, at)
    checking = ledger.open_account(s, username, accounts.FIRST_ASSET, ledger.CHECKING, "Checking")
    cash = ledger.system(s, accounts.FIRST_ASSET, ledger.SYS_CASH)
    ledger.post_at(s, "seed-" + username, "DEPOSIT", ledger.BANK, "Opening deposit",
                   [(cash.id, -cents), (checking.id, cents)], at)


# -- DemoHistory

class History:
    def __init__(self, s):
        self.s = s
        self.seq = 0
        self.random = JavaRandom(20261021)

    def seed(self, days, customer, second):
        s = self.s
        r = self.random
        begin = start(days)
        cash = ledger.system(s, "USD", ledger.SYS_CASH)
        equity = ledger.system(s, "USD", ledger.SYS_EQUITY)
        self.post("capital", "CAPITAL", ledger.BANK, "Paid-in capital", begin - HOUR,
                  (cash.id, -100000000), (equity.id, 100000000))
        checking = self.first(customer, "USD", ledger.CHECKING)
        savings = ledger.open_account(s, customer, "USD", ledger.SAVINGS, "Savings")
        checking2 = self.first(second, "USD", ledger.CHECKING)
        fees = ledger.system(s, "USD", ledger.SYS_FEES)
        interest = ledger.system(s, "USD", ledger.SYS_INTEREST)
        tape = [m for m in markets.all_markets(s) if m.id == m.base + "-" + m.quote and not chain.handles(m.base)]
        traders = [customer, second] + list(DESKS)
        for m in tape:
            self.fund(MAKER, m, 2000, begin)
            for trader in traders:
                self.fund(trader, m, 40 if trader.startswith("@") else 1, begin)
        price = [m.index_price for m in tape]
        for d in range(days):
            day = begin + d * DAY
            if d % 14 == 1:
                self.move("payroll", "DEPOSIT", customer, "Payroll - Northwind Ltd", day + HOUR, cash, checking,
                          420000)
            if d % 14 == 8:
                self.move("payroll", "DEPOSIT", second, "Payroll - Contoso Labs", day + HOUR, cash, checking2,
                          310000)
            spends = 1 + r.next_int(3)
            for n in range(spends):
                cents = 800 + r.next_int(11200)
                merchant = MERCHANTS[r.next_int(len(MERCHANTS))]
                self.move("card", "CARD", customer, merchant, day + (3 + 3 * n) * HOUR + r.next_int(3600000),
                          checking, cash, cents)
                if r.next_int(2) == 0:
                    merchant = MERCHANTS[r.next_int(len(MERCHANTS))]
                    self.move("card", "CARD", second, merchant, day + (4 + 3 * n) * HOUR, checking2, cash,
                              500 + r.next_int(6000))
            if d % 7 == 3:
                self.move("rent", "TRANSFER", customer, "Rent share", day + 10 * HOUR, checking, checking2, 45000)
            if d % 7 == 5:
                self.move("save", "TRANSFER", customer, "To savings", day + 11 * HOUR, checking, savings, 30000)
            if d % 10 == 6:
                self.post("wire", "WITHDRAWAL", customer, "Wire to brokerage, fee 15.00", day + 12 * HOUR,
                          (checking.id, -21500), (cash.id, 20000), (fees.id, 1500))
            if d % 30 == 29:
                held = max(0, ledger.owned(s, customer, savings.id).balance)
                paid = max(1, held * 40 // 10000)
                self.move("interest", "INTEREST", ledger.BANK, "Savings interest 0.40%", day + 23 * HOUR,
                          interest, savings, paid)
            for i, m in enumerate(tape):
                count = 140 + r.next_int(40) if d >= days - 2 else 10 + r.next_int(10)
                for t in range(count):
                    index = m.index_price
                    drift = jdiv(index - price[i], 20)
                    shock = jdiv(price[i] * (r.next_int(2001) - 1000), 100000)
                    price[i] = max(jdiv(index, 2), price[i] + drift + shock)
                    trader = traders[r.next_int(len(traders))]
                    buys = r.next_boolean()
                    self.trade(m, price[i], trader, buys, day + (t * 24 * HOUR) // count + r.next_int(600000))

    def fund(self, owner, m, units, at):
        s = self.s
        wallet = self.first(owner, m.base, ledger.WALLET)
        checking = self.first(owner, m.quote, ledger.CHECKING)
        coin = units * markets.scale(ledger.asset(s, m.base))
        reserve = ledger.system(s, m.base, ledger.SYS_CHAIN)
        self.post("fund-" + m.base, "DEPOSIT", owner, "Coins deposited", at, (reserve.id, -coin), (wallet.id, coin))
        if owner.startswith("@"):
            quote = units * m.index_price
            cash = ledger.system(s, m.quote, ledger.SYS_CASH)
            self.post("fund-" + m.quote, "DEPOSIT", owner, "Trading float", at, (cash.id, -quote),
                      (checking.id, quote))

    def trade(self, m, price, trader, buys, at):
        s = self.s
        scale = markets.scale(ledger.asset(s, m.base))
        lots = 1 + self.random.next_int(400 if trader.startswith("@") else 60)
        quantity = lots * m.lot
        notional = jdiv(price * quantity, scale)
        if notional <= 0:
            return
        fee = max(1, jdiv(notional * 20, 10000))
        t_wallet = self.first(trader, m.base, ledger.WALLET)
        t_cash = self.first(trader, m.quote, ledger.CHECKING)
        m_wallet = self.first(MAKER, m.base, ledger.WALLET)
        m_cash = self.first(MAKER, m.quote, ledger.CHECKING)
        fees = ledger.system(s, m.quote, ledger.SYS_FEES)
        if buys:
            legs = ((t_cash.id, -(notional + fee)), (m_cash.id, notional), (fees.id, fee),
                    (m_wallet.id, -quantity), (t_wallet.id, quantity))
        else:
            legs = ((t_wallet.id, -quantity), (m_wallet.id, quantity), (m_cash.id, -notional),
                    (t_cash.id, notional - fee), (fees.id, fee))
        entry = self.post("trade", "TRADE", trader, ("Buy " if buys else "Sell ") + m.id, at, *legs)
        if entry is None:
            return
        s.execute(text("INSERT INTO trade (id, market, buy_order, sell_order, buyer, seller, taker_side, price, "
                       "quantity, buyer_paid, seller_got, fee, entry_id, created_at) VALUES (:id, :m, '', '', :b, "
                       ":sl, :side, :p, :q, :bp, :sg, :f, :e, :at)"),
                  {"id": ids.next_id(), "m": m.id, "b": trader if buys else MAKER, "sl": MAKER if buys else trader,
                   "side": "BUY" if buys else "SELL", "p": price, "q": quantity,
                   "bp": notional + fee if buys else notional, "sg": notional if buys else notional - fee,
                   "f": fee, "e": entry, "at": at})

    def move(self, tag, kind, initiator, memo, at, frm, to, amount):
        self.post(tag, kind, initiator, memo, at, (frm.id, -amount), (to.id, amount))

    def post(self, tag, kind, initiator, memo, at, *legs):
        key = "demo-history:%s:%d" % (tag, self.seq)
        self.seq += 1
        # Each post is its own transaction in the Java server: a refused one
        # (a card spend the account cannot cover) takes back what it wrote.
        try:
            with self.s.begin_nested():
                return ledger.post_at(self.s, key, kind, initiator, memo, list(legs), at).id
        except Status:
            return None

    def first(self, owner, asset, kind):
        for a in ledger.accounts_of(self.s, owner):
            if a.asset == asset and a.kind == kind:
                return a
        return ledger.open_account(self.s, owner, asset, kind, asset + " wallet" if kind == ledger.WALLET
                                   else "Checking")


# -- MarketMaker

_maker_random = JavaRandom(clock.wall())


def maker_enabled():
    return config.is_development() and str(config.get("bastion.market-maker.enabled")).strip().lower() == "true"


def maker_start(s):
    if not maker_enabled():
        return
    markets.seed(s)
    for m in markets.all_markets(s):
        _fund(s, m.quote, ledger.CHECKING)
        if not chain.handles(m.base):
            _fund(s, m.base, ledger.WALLET)
    quote(s)
    s.commit()


def maker_tick(s):
    if not maker_enabled():
        return
    for m in markets.all_markets(s):
        step = jdiv(m.index_price * (_maker_random.next_int(61) - 30), 10000)
        markets.index(s, m.id, m.index_price + step)
    quote(s)
    s.commit()


def quote(s):
    for o in list(s.scalars(select(TradeOrder).where(TradeOrder.owner == MAKER, TradeOrder.status == exchange.OPEN)
                            .order_by(TradeOrder.created_at.desc()))):
        exchange.cancel(s, MAKER, o.id)
    for m in markets.all_markets(s):
        scale = markets.scale(ledger.asset(s, m.base))
        lots = max(1, 5000 * scale // max(1, m.index_price) // m.lot)
        for level in range(1, LEVELS + 1):
            spread = m.index_price * (10 * level) // 10000
            _place(s, m, exchange.BUY, m.index_price - spread, lots * m.lot * level)
            _place(s, m, exchange.SELL, m.index_price + spread, lots * m.lot * level)


def _place(s, m, side, price, quantity):
    if price <= 0:
        return
    try:
        with s.begin_nested():
            exchange.place(s, MAKER, "maker-" + ids.next_id(), {"market": m.id, "side": side,
                                                                "type": exchange.LIMIT, "price": price,
                                                                "quantity": quantity, "budget": 0})
    except Status as spent:
        print("bastion: market maker did not quote %s %s: %s" % (m.id, side, spent))


def _fund(s, asset, kind):
    account = None
    for a in ledger.accounts_of(s, MAKER):
        if a.asset == asset and a.kind == kind:
            account = a
    if account is None:
        account = ledger.open_account(s, MAKER, asset, kind, "market maker")
    elif account.balance > 0:
        return
    a = ledger.asset(s, asset)
    amount = 100000000 if a.kind == "FIAT" else 100 * markets.scale(a)
    cash = ledger.system(s, asset, ledger.SYS_CASH)
    ledger.post(s, "market-maker-fund-" + asset, "DEPOSIT", MAKER, "market maker float",
                [(cash.id, -amount), (account.id, amount)])
