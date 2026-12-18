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
"""``InsightsEndpoint``: balance history, cash flow, allocation and
candles (``InsightsApi``), computed from postings and trades."""
from flask import Blueprint, request

from bastion import clock
from bastion.books import books
from bastion.books.books_endpoint import clamp, number
from bastion.exchange import markets
from bastion.ledger import ledger
from bastion.money import devices
from bastion.web import endpoint

bp = Blueprint("insights", __name__)

MINUTE = 60000
_LIMIT = ("accounts", "bastion.api.per-minute", 60, "principal")


@bp.route("/api/accounts/<account_id>/balance-history", methods=["GET"])
@endpoint(limit=_LIMIT)
def balance_history(s, account_id):
    owner = devices.customer()
    account = ledger.owned(s, owner, account_id)
    n = clamp(request.args.get("days"), 30, 366)
    today = books.day(clock.wall())
    start = today - (n - 1) * books.DAY
    balance = books.num(books.rows(s, "SELECT COALESCE(SUM(amount), 0) AS t FROM posting WHERE account_id = :i "
                                      "AND created_at < :s", {"i": account.id, "s": start})[0], "t")
    found = books.rows(s, "SELECT amount, created_at FROM posting WHERE account_id = :i AND created_at >= :s "
                          "ORDER BY created_at ASC, id ASC", {"i": account.id, "s": start})
    out = []
    at = 0
    d = start
    while d <= today:
        while at < len(found) and books.num(found[at], "created_at") < d + books.DAY:
            balance += books.num(found[at], "amount")
            at += 1
        out.append({"day": d, "balance": balance})
        d += books.DAY
    return out


@bp.route("/api/insights/cashflow", methods=["GET"])
@endpoint(limit=_LIMIT)
def cashflow(s):
    owner = devices.customer()
    asset = request.args.get("asset")
    code = asset if asset else "USD"
    ledger.asset(s, code)
    n = clamp(request.args.get("days"), 30, 366)
    today = books.day(clock.wall())
    start = today - (n - 1) * books.DAY
    per_entry = {}
    for r in books.rows(s, "SELECT p.entry_id AS entry_id, p.amount AS amount, p.created_at AS created_at "
                           "FROM posting p JOIN ledger_account a ON a.id = p.account_id WHERE a.owner = :o "
                           "AND a.asset = :a AND p.created_at >= :s ORDER BY p.created_at ASC",
                        {"o": owner, "a": code, "s": start}):
        e = per_entry.setdefault(books.st(r, "entry_id"), [books.num(r, "created_at"), 0])
        e[1] += books.num(r, "amount")
    per_day = {}
    d = start
    while d <= today:
        per_day[d] = [0, 0]
        d += books.DAY
    for at, net in per_entry.values():
        day = per_day.get(books.day(at))
        if day is None or net == 0:
            continue
        if net > 0:
            day[0] += net
        else:
            day[1] -= net
    return [{"day": k, "inflow": v[0], "outflow": v[1], "net": v[0] - v[1]} for k, v in sorted(per_day.items())]


@bp.route("/api/insights/allocation", methods=["GET"])
@endpoint(limit=_LIMIT)
def allocation(s):
    owner = devices.customer()
    held = {}
    for a in ledger.accounts_of(s, owner):
        held[a.asset] = held.get(a.asset, 0) + a.balance
    usd = {k: books.usd(s, k, held[k]) for k in sorted(held)}
    total = sum(usd.values())
    out = []
    for k in sorted(held):
        v = usd[k]
        # Java's long division truncates toward zero.
        bps = 0 if total <= 0 else (abs(v) * 10000 // total) * (-1 if v < 0 else 1)
        out.append({"asset": k, "amount": held[k], "usdCents": v, "basisPoints": bps})
    return out


@bp.route("/api/exchange/markets/<market_id>/candles", methods=["GET"])
@endpoint(limit=("exchange", "bastion.api.per-minute", 60, "principal"))
def candles(s, market_id):
    markets.get(s, market_id)
    step = number(request.args.get("interval"), 0)
    step = 60 * MINUTE if step <= 0 else step
    if step < MINUTE or step > books.DAY:
        step = MINUTE if step < MINUTE else books.DAY
    n = clamp(request.args.get("limit"), 168, 500)
    now = clock.wall()
    last = now - now % step
    start = last - (n - 1) * step
    before = books.rows(s, "SELECT price FROM trade WHERE market = :m AND created_at < :s "
                           "ORDER BY created_at DESC LIMIT 1", {"m": market_id, "s": start})
    close = books.num(before[0], "price") if before else -1
    trades = books.rows(s, "SELECT price, quantity, buyer_paid, created_at FROM trade WHERE market = :m "
                           "AND created_at >= :s ORDER BY created_at ASC, id ASC", {"m": market_id, "s": start})
    out = []
    at = 0
    t0 = start
    while t0 <= last:
        open_ = -1
        high = low = volume = quote = count = 0
        while at < len(trades) and books.num(trades[at], "created_at") < t0 + step:
            t = trades[at]
            at += 1
            price = books.num(t, "price")
            if open_ < 0:
                open_ = high = low = price
            high = max(high, price)
            low = min(low, price)
            close = price
            volume += books.num(t, "quantity")
            quote += books.num(t, "buyer_paid")
            count += 1
        if count == 0:
            if close >= 0:
                out.append({"start": t0, "open": close, "high": close, "low": close, "close": close, "volume": 0,
                            "quoteVolume": 0, "trades": 0})
        else:
            out.append({"start": t0, "open": open_, "high": high, "low": low, "close": close, "volume": volume,
                        "quoteVolume": quote, "trades": count})
        t0 += step
    return out
