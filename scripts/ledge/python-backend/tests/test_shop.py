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
"""``ShopTest``, ported."""
import api
from ledge.account import accounts
from ledge.shop import shop


def test_scarves_are_bought_once_and_equipped_only_when_owned(client):
    who = api.player("shopper")
    assert len(api.ok(api.get(client, "/api/shop", who))) == 9
    assert api.post(client, "/api/shop/buy", who, {"itemId": "scarf-teal"}).status_code == 402
    # Coin packs and ad-free cost real money and are never sold for coins.
    assert api.post(client, "/api/shop/buy", who, {"itemId": "coins-small"}).status_code == 404
    assert api.post(client, "/api/shop/buy", who, {"itemId": "adfree"}).status_code == 404
    assert api.post(client, "/api/shop/equip", who, {"scarf": "scarf-teal"}).status_code == 403
    api.ok(api.post(client, "/api/shop/receipt", who,
                    {"store": "play", "sku": "ledge.coins.small", "transactionId": "tx-shopper", "receipt": "r"}))
    wallet = api.ok(api.post(client, "/api/shop/buy", who, {"itemId": "scarf-teal"}))
    assert wallet["coins"] == accounts.START_COINS + 500 - 150
    assert "scarf-teal" in wallet["owned"]
    assert wallet["scarf"] == "scarf-ember"
    assert api.post(client, "/api/shop/buy", who, {"itemId": "scarf-teal"}).status_code == 409
    assert api.ok(api.post(client, "/api/shop/equip", who, {"scarf": "scarf-teal"}))["scarf"] == "scarf-teal"


def test_ad_free_is_owned_once_bought(client):
    who = api.player("adhater")
    wallet = api.ok(api.post(client, "/api/shop/receipt", who,
                             {"store": "play", "sku": "ledge.adfree", "transactionId": "tx-adfree", "receipt": "r"}))
    assert "adfree" in wallet["owned"]
    assert wallet["coins"] == accounts.START_COINS
    # It is not a scarf to wear.
    assert api.post(client, "/api/shop/equip", who, {"scarf": "adfree"}).status_code == 403


def test_a_receipt_is_redeemed_once_and_only_by_its_owner(client):
    who = api.player("buyer")
    thief = api.player("thief")
    receipt = {"store": "itunes", "sku": "ledge.coins.large", "transactionId": "tx-1001", "receipt": "opaque"}
    assert api.ok(api.post(client, "/api/shop/receipt", who, receipt))["coins"] == accounts.START_COINS + 3000
    # The app retries after a lost answer: the same purchase, granted once.
    assert api.ok(api.post(client, "/api/shop/receipt", who, receipt))["coins"] == accounts.START_COINS + 3000
    assert api.post(client, "/api/shop/receipt", thief, receipt).status_code == 409
    assert api.post(client, "/api/shop/receipt", who, {"store": "itunes", "sku": "ledge.coins.huge",
                                                       "transactionId": "tx-2", "receipt": "r"}).status_code == 404


def test_an_ad_nonce_pays_once(client):
    who = api.player("watcher")
    assert api.ok(api.post(client, "/api/shop/ad-reward", who, {"nonce": "ad-77"}))["coins"] == \
        accounts.START_COINS + 15
    assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "ad-77"}).status_code == 409
    assert api.post(client, "/api/shop/ad-reward", who, {}).status_code != 200
    # A client mints its own nonces, so the day's count is what bounds it.
    for i in range(1, shop.AD_REWARDS_PER_DAY):
        assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "cap-%d" % i}).status_code == 200
    assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "cap-over"}).status_code == 429
