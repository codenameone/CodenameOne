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
"""``ShopTest``, ported: spending ink coins, store receipts and rewarded
ads. The test profile checks receipts with the simulated store, which
accepts any of them."""
import api
from papercut.account import accounts
from papercut.shop import shop


def test_papers_are_bought_once_and_equipped_only_when_owned(client):
    who = api.player("shopper")
    items = api.ok(api.get(client, "/api/shop", who))
    assert len(items) == 9
    assert list(items[0]) == ["id", "name", "kind", "priceCoins", "sku", "colour"]
    assert api.post(client, "/api/shop/buy", who, {"itemId": "quill-kraft"}).status_code == 402
    # A coin pack costs real money and is never sold for coins.
    assert api.post(client, "/api/shop/buy", who, {"itemId": "coins-small"}).status_code == 404
    assert api.post(client, "/api/shop/equip", who, {"quill": "quill-kraft"}).status_code == 403
    api.ok(api.post(client, "/api/shop/receipt", who, {"store": "play", "sku": "papercut.coins.small",
                                                      "transactionId": "tx-shopper", "receipt": "r"}))
    wallet = api.ok(api.post(client, "/api/shop/buy", who, {"itemId": "quill-kraft"}))
    assert list(wallet) == ["inkCoins", "erasers", "owned", "quill"]
    assert wallet["inkCoins"] == accounts.START_COINS + 500 - 150
    assert "quill-kraft" in wallet["owned"]
    assert api.post(client, "/api/shop/buy", who, {"itemId": "quill-kraft"}).status_code == 409
    equipped = api.ok(api.post(client, "/api/shop/equip", who, {"quill": "quill-kraft"}))
    assert equipped["quill"] == "quill-kraft"


def test_spare_erasers_are_bought_in_pairs_and_spent_together(client):
    who = api.player("eraser")
    wallet = api.ok(api.post(client, "/api/shop/buy", who, {"itemId": "erasers-2"}))
    assert wallet["erasers"] == 2
    assert wallet["inkCoins"] == accounts.START_COINS - 40
    used = api.ok(api.post(client, "/api/shop/use-erasers", who))
    assert used["erasers"] == 0


def test_a_receipt_is_redeemed_once_and_only_by_its_owner(client):
    who = api.player("buyer")
    thief = api.player("thief")
    receipt = {"store": "itunes", "sku": "papercut.coins.large", "transactionId": "tx-1001", "receipt": "opaque"}
    first = api.ok(api.post(client, "/api/shop/receipt", who, receipt))
    assert first["inkCoins"] == accounts.START_COINS + 3000
    # The app retries after a lost answer: the same purchase, granted once.
    again = api.ok(api.post(client, "/api/shop/receipt", who, receipt))
    assert again["inkCoins"] == accounts.START_COINS + 3000
    assert api.post(client, "/api/shop/receipt", thief, receipt).status_code == 409
    assert api.post(client, "/api/shop/receipt", who, {"store": "itunes", "sku": "papercut.coins.huge",
                                                      "transactionId": "tx-2", "receipt": "r"}).status_code == 404


def test_an_ad_nonce_pays_once(client):
    who = api.player("watcher")
    paid = api.ok(api.post(client, "/api/shop/ad-reward", who, {"nonce": "ad-77"}))
    assert paid["inkCoins"] == accounts.START_COINS + 15
    assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "ad-77"}).status_code == 409
    assert api.post(client, "/api/shop/ad-reward", who, {}).status_code != 200
    # A client mints its own nonces, so the day's count is what bounds it.
    for i in range(1, shop.AD_REWARDS_PER_DAY):
        assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "cap-%d" % i}).status_code == 200
    assert api.post(client, "/api/shop/ad-reward", who, {"nonce": "cap-over"}).status_code == 429
