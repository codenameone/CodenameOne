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
"""``Shop``: the wallet -- coins (earned by winning and by rewarded ads),
gems (bought) and the cosmetic items they unlock."""
from sqlalchemy import select

from skirmish import clock, ids
from skirmish.account import accounts, lists
from skirmish.domain import Profile, StorePurchase
from skirmish.shop import catalog, receipts
from skirmish.text import one_of, optional
from skirmish.web import Status, string

AD_REWARDS_PER_DAY = 3
AD_REWARD_COINS = 25


def wallet(s, username):
    return to_dto(_profile(s, username))


def buy(s, username, item_id):
    """Spends coins or gems on a cosmetic."""
    item = catalog.item(item_id)
    if item is None or len(item["sku"]) > 0:
        raise Status(404, "That is not for sale for coins or gems")
    accounts.hold(s, username)
    p = _profile(s, username)
    if lists.contains(p.owned, item["id"]):
        raise Status(409, "You already own it")
    if p.coins < item["priceCoins"] or p.gems < item["priceGems"]:
        raise Status(402, "Not enough coins or gems")
    p.coins = p.coins - item["priceCoins"]
    p.gems = p.gems - item["priceGems"]
    _grant(p, item["id"])
    return to_dto(p)


def equip(s, username, arena):
    p = _profile(s, username)
    owned = False
    for id in lists.split(p.owned):
        unlocked = catalog.arena_of(id)
        owned = owned or (unlocked is not None and unlocked == arena)
    if not owned:
        raise Status(403, "You do not own that arena")
    p.arena = arena
    return to_dto(p)


def receipt(s, username, body):
    """Grants a store purchase once its receipt checks out. The store's
    transaction id is the row's key, so replaying a receipt grants
    nothing."""
    if body is None:
        raise Status(400, "No receipt")
    store = one_of(string(body, "store"), ("itunes", "play", "simulator"), "", "the store")
    sku = string(body, "sku")
    item = catalog.by_sku(sku)
    if item is None:
        raise Status(404, "Unknown product")
    transaction = receipts.verify(store, sku, optional(string(body, "transactionId"), 190, "the transaction"),
                                  string(body, "receipt"))
    if transaction is None:
        raise Status(402, "The store did not confirm this purchase")
    return redeem(s, username, store, item, transaction)


def redeem(s, username, store, item, transaction):
    accounts.hold(s, username)
    p = _profile(s, username)
    key = ids.sha256(transaction)
    seen = s.get(StorePurchase, key)
    if seen is not None:
        if seen.username != username:
            raise Status(409, "That purchase belongs to another account")
        return to_dto(p)
    gems = catalog.gems(item)
    s.add(StorePurchase(id=key, username=username, store=store, sku=item["sku"], gems=gems,
                        created_at=clock.wall()))
    if gems > 0:
        p.gems = p.gems + gems
    else:
        _grant(p, item["id"])
    return to_dto(p)


def ad_reward(s, username):
    """The reward for a watched rewarded ad: a few coins, a few times a day.

    The cap is the guard here. In production, have the ad network call the
    server directly (AdMob's server-side verification) and grant from that
    callback, so not even a modified app can claim a reward it did not
    earn."""
    accounts.hold(s, username)
    p = _profile(s, username)
    today = clock.day_of(clock.now())
    if p.ad_day != today:
        p.ad_day = today
        p.ad_count = 0
    if p.ad_count >= AD_REWARDS_PER_DAY:
        raise Status(429, "That is all the rewards for today")
    p.ad_count = p.ad_count + 1
    p.coins = p.coins + AD_REWARD_COINS
    return to_dto(p)


def _grant(p, item_id):
    if not lists.contains(p.owned, item_id):
        p.owned = item_id if len(p.owned) == 0 else p.owned + "," + item_id


def purchases_of(s, username):
    """``Shop.purchasesOf``: the store, the product and when, newest first;
    the time is ``Instant.toString()``."""
    rows = s.scalars(select(StorePurchase).where(StorePurchase.username == username)
                     .order_by(StorePurchase.created_at.desc(), StorePurchase.id.asc())).all()
    return ["%s %s %s" % (p.store, p.sku, clock.instant(p.created_at)) for p in rows]


def _profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p


def to_dto(p):
    """``WalletDto``, its keys in the record's order."""
    left = AD_REWARDS_PER_DAY - p.ad_count if p.ad_day == clock.day_of(clock.now()) else AD_REWARDS_PER_DAY
    return {"coins": p.coins, "gems": p.gems, "owned": lists.split(p.owned), "arena": p.arena,
            "adRewardsLeft": left}
