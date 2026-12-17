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
"""``Catalog``: what the shop sells. Card backs and rebuy packs cost coins;
coins are store products, named by their SKU."""

CARD_BACK = "CARD_BACK"
REBUYS = "REBUYS"
COINS = "COINS"
# The card back every player owns from the start.
FREE_CARD_BACK = "back-red"
# The consumable: two rebuy tokens, each a fresh stack when you bust.
REBUYS_ITEM = "rebuys-2"
REBUYS_PER_PACK = 2


def _item(id, name, kind, price, sku, colour):
    # ShopItemDto(id, name, kind, priceCoins, sku, colour)
    return {"id": id, "name": name, "kind": kind, "priceCoins": price, "sku": sku, "colour": colour}


ITEMS = [
    _item(FREE_CARD_BACK, "House Red", CARD_BACK, 0, None, "#b3202a"),
    _item("back-midnight", "Midnight Blue", CARD_BACK, 150, None, "#1b2a4a"),
    _item("back-doily", "Grandma's Doily", CARD_BACK, 250, None, "#f2e8d5"),
    _item("back-leopard", "Leopard Lounge", CARD_BACK, 400, None, "#c8913a"),
    _item("back-neon", "Neon Strip", CARD_BACK, 600, None, "#ff2bd6"),
    _item("back-gold", "Solid Gold", CARD_BACK, 1200, None, "#d4af37"),
    _item(REBUYS_ITEM, "Two Rebuy Tokens", REBUYS, 40, None, None),
    _item("coins-small", "Pocket Change", COINS, 0, "tells.coins.small", None),
    _item("coins-large", "Briefcase of Coins", COINS, 0, "tells.coins.large", None),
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
    if item["sku"] == "tells.coins.small":
        return 500
    if item["sku"] == "tells.coins.large":
        return 3000
    return 0
