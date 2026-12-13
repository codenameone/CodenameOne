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
"""``Shop``: buying card backs and rebuys with coins, redeeming store purchases, and the
coins a watched ad pays."""
from sqlalchemy import func, select, update

from tells import clock, ids
from tells.account import lists
from tells.domain import AdNonce, Profile, StorePurchase
from tells.shop import catalog, receipts
from tells.text import one_of, optional, required
from tells.web import Status

AD_REWARD = 15
AD_REWARDS_PER_DAY = 10


def wallet(s, username):
    return to_dto(_profile(s, username))


def buy(s, username, item_id):
    """A card back (once) or a pack of spare rebuys (any number of times)."""
    item = catalog.by_id(item_id or "")
    if item is None or item["kind"] == catalog.COINS:
        # Coin packs cost real money and only come through a receipt.
        raise Status(404, "No such item")
    _hold(s, username)
    p = _profile(s, username)
    if item["kind"] == catalog.CARD_BACK and lists.contains(p.owned, item["id"]):
        raise Status(409, "You already own that card back")
    if p.coins < item["priceCoins"]:
        raise Status(402, "Not enough coins")
    p.coins = p.coins - item["priceCoins"]
    if item["kind"] == catalog.CARD_BACK:
        p.owned = item["id"] if len(p.owned) == 0 else p.owned + "," + item["id"]
    else:
        p.rebuys = p.rebuys + catalog.REBUYS_PER_PACK
    return to_dto(p)


def equip(s, username, card_back):
    _hold(s, username)
    p = _profile(s, username)
    if card_back is None or not lists.contains(p.owned, card_back):
        raise Status(403, "You do not own that card back")
    p.card_back = card_back
    return to_dto(p)


def use_rebuys(s, username):
    """Spends every spare rebuy, at the start of a run that takes them."""
    _hold(s, username)
    p = _profile(s, username)
    p.rebuys = 0
    return to_dto(p)


def receipt(s, username, body):
    if body is None:
        raise Status(400, "No receipt")
    store = one_of(body.get("store"), ("itunes", "play", "simulator"), "", "the store")
    sku = body.get("sku")
    item = catalog.by_sku(sku)
    if item is None:
        raise Status(404, "Unknown product")
    transaction = receipts.verify(store, sku, optional(body.get("transactionId"), 190, "the transaction"),
                                  body.get("receipt"))
    if transaction is None:
        raise Status(402, "The store did not confirm this purchase")
    return redeem(s, username, store, item, transaction)


def redeem(s, username, store, item, transaction):
    """Grants a confirmed purchase once: the transaction's digest is the key,
    so a receipt replayed on another account is refused."""
    _hold(s, username)
    p = _profile(s, username)
    key = ids.sha256(transaction)
    seen = s.get(StorePurchase, key)
    if seen is not None:
        if seen.username != username:
            raise Status(409, "That purchase belongs to another account")
        return to_dto(p)
    coins = catalog.coins(item)
    s.add(StorePurchase(id=key, username=username, store=store, sku=item["sku"], coins=coins,
                        created_at=clock.wall()))
    p.coins = p.coins + coins
    return to_dto(p)


def ad_reward(s, username, nonce_value):
    nonce = required(nonce_value, 190, "the ad nonce")
    _hold(s, username)
    p = _profile(s, username)
    key = ids.sha256(nonce)
    if s.get(AdNonce, key) is not None:
        raise Status(409, "That ad was already rewarded")
    day_start = clock.now() // 86400000 * 86400000
    if s.scalar(select(func.count()).select_from(AdNonce).where(
            AdNonce.username == username, AdNonce.created_at > day_start)) >= AD_REWARDS_PER_DAY:
        raise Status(429, "That's all the ads for today")
    s.add(AdNonce(id=key, username=username, created_at=clock.wall()))
    p.coins = p.coins + AD_REWARD
    return to_dto(p)


def to_dto(p):
    # WalletDto(coins, rebuys, owned, cardBack)
    return {"coins": p.coins, "rebuys": p.rebuys, "owned": lists.split(p.owned), "cardBack": p.card_back}


def _hold(s, username):
    """``ProfileRepository.hold``: the profile's row lock, so two purchases
    by one player queue up."""
    if s.execute(update(Profile).where(Profile.username == username)
                 .values(created_at=Profile.created_at)).rowcount == 0:
        raise Status(404, "No such account")


def _profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p
