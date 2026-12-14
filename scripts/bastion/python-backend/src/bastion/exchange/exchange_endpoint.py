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
"""``ExchangeEndpoint``: markets, the book, orders and trades, and the
crypto addresses and withdrawals (``ExchangeApi``)."""
from flask import Blueprint, request
from sqlalchemy import func, select

from bastion import clock, ids
from bastion.audit import audit
from bastion.chain import chain
from bastion.domain import Trade, TradeOrder
from bastion.exchange import crypto_wallets, exchange, markets
from bastion.ledger import ledger
from bastion.money import devices, money
from bastion.web import Status, body, endpoint, number, string

bp = Blueprint("exchange", __name__)

DEPTH = 20
EXCHANGE = ("exchange", "bastion.api.per-minute", 60, "principal")
CRYPTO = ("crypto", "bastion.api.per-minute", 60, "principal")
ACCOUNTS = ("accounts", "bastion.api.per-minute", 60, "principal")


def market_dto(m):
    return {"id": m.id, "base": m.base, "quote": m.quote, "lot": m.lot, "indexPrice": m.index_price,
            "lastPrice": m.last_price}


def depth(s, market_id, side):
    price = TradeOrder.price
    q = (select(price, func.sum(TradeOrder.quantity), func.sum(TradeOrder.filled), func.count())
         .where(TradeOrder.market == market_id).where(TradeOrder.side == side)
         .where(TradeOrder.status == exchange.OPEN).group_by(price)
         .order_by(price.desc() if side == exchange.BUY else price).limit(DEPTH))
    return [{"price": int(r[0]), "quantity": int(r[1] or 0) - int(r[2] or 0), "orders": int(r[3])}
            for r in s.execute(q)]


@bp.route("/api/exchange/markets", methods=["GET"])
@endpoint(limit=EXCHANGE)
def list_markets(s):
    return [market_dto(m) for m in markets.all_markets(s)]


@bp.route("/api/exchange/markets/<market_id>/book", methods=["GET"])
@endpoint(limit=EXCHANGE)
def book(s, market_id):
    m = markets.get(s, market_id)
    return {"market": m.id, "bids": depth(s, m.id, exchange.BUY), "asks": depth(s, m.id, exchange.SELL)}


@bp.route("/api/exchange/markets/<market_id>/ticker", methods=["GET"])
@endpoint(limit=EXCHANGE)
def ticker(s, market_id):
    m = markets.get(s, market_id)
    bids = depth(s, m.id, exchange.BUY)
    asks = depth(s, m.id, exchange.SELL)
    return {"market": m.id, "indexPrice": m.index_price, "lastPrice": m.last_price,
            "bestBid": bids[0]["price"] if bids else 0, "bestAsk": asks[0]["price"] if asks else 0,
            "at": clock.wall()}


def order_request(b):
    """``NewOrderDto`` with Java's defaults for what is absent."""
    if b is None:
        return None
    return {"market": string(b, "market"), "side": string(b, "side"), "type": string(b, "type"),
            "price": number(b, "price"), "quantity": number(b, "quantity"), "budget": number(b, "budget")}


@bp.route("/api/exchange/orders", methods=["POST"])
@endpoint(limit=EXCHANGE)
def place(s):
    owner = devices.customer()
    device = devices.require(s, owner)
    money.require_trusted(device)
    return exchange.place(s, owner, request.headers.get("Idempotency-Key"), order_request(body()), True)


@bp.route("/api/exchange/orders/<order_id>", methods=["DELETE"])
@endpoint(limit=EXCHANGE)
def cancel(s, order_id):
    return exchange.cancel(s, devices.customer(), order_id)


@bp.route("/api/exchange/orders", methods=["GET"])
@endpoint(limit=EXCHANGE)
def open_orders(s):
    return [exchange.dto(o) for o in exchange.open_orders(s, devices.customer())]


@bp.route("/api/exchange/trades", methods=["GET"])
@endpoint(limit=EXCHANGE)
def trades(s):
    owner = devices.customer()
    out = []
    for t in s.scalars(select(Trade).where((Trade.buyer == owner) | (Trade.seller == owner))
                       .order_by(Trade.created_at.desc(), Trade.id.desc()).limit(200)):
        bought = t.buyer == owner
        side = exchange.BUY if bought else exchange.SELL
        taker = side == t.taker_side
        out.append({"id": t.id, "market": t.market, "side": side, "taker": taker, "price": t.price,
                    "quantity": t.quantity, "quote": t.buyer_paid if bought else t.seller_got,
                    "fee": t.fee if taker else 0, "createdAt": t.created_at})
    return out


@bp.route("/api/crypto/addresses", methods=["GET"])
@endpoint(limit=CRYPTO)
def addresses(s):
    return crypto_wallets.list_of(s, devices.customer())


@bp.route("/api/crypto/addresses", methods=["POST"])
@endpoint(limit=CRYPTO)
def add_address(s):
    owner = devices.customer()
    device = devices.require(s, owner)
    money.require_trusted(device)
    return crypto_wallets.add(s, owner, body())


@bp.route("/api/crypto/addresses/<address_id>", methods=["DELETE"])
@endpoint(limit=CRYPTO)
def remove_address(s, address_id):
    owner = devices.customer()
    devices.require(s, owner)
    return crypto_wallets.remove(s, owner, address_id)


@bp.route("/api/accounts/<account_id>/crypto-withdraw", methods=["POST"])
@endpoint(limit=ACCOUNTS)
def withdraw_crypto(s, account_id):
    owner = devices.customer()
    frm = ledger.movable(s, owner, account_id)
    if frm.kind != ledger.WALLET:
        raise ids.refused(400, "coins-withdrawn-wallet", "Coins are withdrawn from a wallet")
    device = devices.require(s, owner)
    money.require_trusted(device)
    b = body()
    if b is None:
        raise ids.refused(400, "send-address-amount", "Send the address and the amount")
    try:
        address = crypto_wallets.owned(s, owner, string(b, "addressId"))
    except Status:
        audit.append_now(s, owner, "CRYPTO_OUT_REFUSED", frm.id, "address not allow-listed")
        raise ids.refused(403, "withdraw-address-list", "Withdraw only to an address on your list")
    if address.asset != frm.asset:
        raise ids.refused(400, "address-wrong-asset", "That address is for {0}", address.asset)
    if clock.wall() < address.usable_at:
        audit.append_now(s, owner, "CRYPTO_OUT_REFUSED", address.id, "cooling off until " + ids.instant(address.usable_at))
        raise ids.refused(409, "address-new-used", "That address is new: it can be used from {0}",
                          ids.instant(address.usable_at))
    address_id = address.id
    try:
        return money.withdraw_crypto(s, owner, request.headers.get("Idempotency-Key"), frm, address,
                                     number(b, "amount"))
    except Status as refused:
        if refused.code == 409:
            s.rollback()
            audit.append_now(s, owner, "CRYPTO_OUT_REFUSED", address_id, refused.reason)
        raise


@bp.route("/api/crypto/deposit-address/<asset>", methods=["GET"])
@endpoint(limit=CRYPTO)
def deposit_address(s, asset):
    devices.customer()
    if not chain.handles(asset):
        return {"live": False, "asset": asset, "address": "", "network": "", "chainId": 0, "confirmations": 0}
    address = chain.deposit_address(s, devices.customer()).address
    from java.com.codename1.crypto.evm import EvmAddress
    return {"live": True, "asset": asset, "address": str(EvmAddress.parse(address).toChecksumString()),
            "network": chain.network(), "chainId": chain.chain_id(), "confirmations": chain.confirmations()}


@bp.route("/api/crypto/chain-transfers", methods=["GET"])
@endpoint(limit=CRYPTO)
def chain_transfers(s):
    return [chain.transfer_dto(t) for t in chain.history(s, devices.customer())]
