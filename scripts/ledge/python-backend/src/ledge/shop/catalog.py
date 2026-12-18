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
"""``Catalog``: what the shop sells. Scarves cost coins; coins and the ad
removal are store products, named by their SKU."""

SCARF = "scarf"
COINS = "coins"
ADFREE = "adfree"
FREE_SCARF = "scarf-ember"
ADFREE_ITEM = "adfree"


def _item(id, name, kind, price, sku, colour):
    # ShopItemDto(id, name, kind, priceCoins, sku, colour)
    return {"id": id, "name": name, "kind": kind, "priceCoins": price, "sku": sku, "colour": colour}


ITEMS = [
    _item(FREE_SCARF, "Ember", SCARF, 0, None, "#ff7648"),
    _item("scarf-teal", "Teal", SCARF, 150, None, "#2bb3a3"),
    _item("scarf-mint", "Mint", SCARF, 250, None, "#8fe3b0"),
    _item("scarf-violet", "Violet", SCARF, 400, None, "#8a5cf6"),
    _item("scarf-midnight", "Midnight", SCARF, 600, None, "#22305a"),
    _item("scarf-gold", "Gold", SCARF, 1200, None, "#f2c14e"),
    _item("coins-small", "Pouch of Coins", COINS, 0, "ledge.coins.small", None),
    _item("coins-large", "Chest of Coins", COINS, 0, "ledge.coins.large", None),
    _item(ADFREE_ITEM, "No Ads", ADFREE, 0, "ledge.adfree", None),
]


def items():
    return [dict(i) for i in ITEMS]


def by_id(item_id):
    for i in ITEMS:
        if i["id"] == item_id:
            return i
    return None


def by_sku(sku):
    for i in ITEMS:
        if i["sku"] is not None and i["sku"] == sku:
            return i
    return None


def coins(item):
    if item["sku"] == "ledge.coins.small":
        return 500
    if item["sku"] == "ledge.coins.large":
        return 3000
    return 0
