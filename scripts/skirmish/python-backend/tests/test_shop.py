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
"""``ShopTest``: spending coins and gems, store receipts and rewarded ads.
The test profile checks receipts with the simulated store, which accepts
any of them."""
import api
from api import get, ok, post

from skirmish.shop import shop


def test_an_item_costs_what_the_catalog_says_and_is_owned_once(client):
    who = api.player("shopper")
    items = ok(get(client, "/api/shop", who))
    assert len(items) >= 6
    assert list(items[0]) == ["id", "name", "kind", "priceCoins", "priceGems", "sku"]
    # 100 coins buys nothing that costs 500.
    assert post(client, "/api/shop/buy", who, {"itemId": "arena-desert"}).status_code == 402
    # A real-money item is never sold for coins.
    assert post(client, "/api/shop/buy", who, {"itemId": "gems-80"}).status_code == 404
    assert post(client, "/api/shop/buy", who, {"itemId": "emotes-taunt"}).status_code == 402
    ok(post(client, "/api/shop/receipt", who, {"store": "play", "sku": "skirmish.gems_80",
                                               "transactionId": "tx-shopper", "receipt": "r"}))
    wallet = ok(post(client, "/api/shop/buy", who, {"itemId": "emotes-taunt"}))
    assert list(wallet) == ["coins", "gems", "owned", "arena", "adRewardsLeft"]
    assert wallet["gems"] == 70
    assert len(wallet["owned"]) >= 2
    assert post(client, "/api/shop/equip", who, {"arena": "arena-frost"}).status_code == 403


def test_a_receipt_is_redeemed_once_and_only_by_its_owner(client):
    who = api.player("buyer")
    thief = api.player("thief")
    receipt = {"store": "itunes", "sku": "skirmish.gems_80", "transactionId": "tx-1001", "receipt": "opaque"}
    first = ok(post(client, "/api/shop/receipt", who, receipt))
    assert first["gems"] == 100
    # The app retries after a lost answer: the same purchase, granted once.
    again = ok(post(client, "/api/shop/receipt", who, receipt))
    assert again["gems"] == 100
    assert post(client, "/api/shop/receipt", thief, receipt).status_code == 409
    assert post(client, "/api/shop/receipt", who, {"store": "itunes", "sku": "nope", "transactionId": "tx-2",
                                                   "receipt": "r"}).status_code == 404


def test_rewarded_ads_are_capped_per_day(client):
    who = api.player("watcher")
    coins = 100
    for i in range(shop.AD_REWARDS_PER_DAY):
        w = ok(post(client, "/api/shop/ad-reward", who, {"nonce": "n%d" % i}))
        coins += shop.AD_REWARD_COINS
        assert w["coins"] == coins
    assert post(client, "/api/shop/ad-reward", who, {"nonce": "more"}).status_code == 429
