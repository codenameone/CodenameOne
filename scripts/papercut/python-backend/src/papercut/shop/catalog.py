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
"""``Catalog``: what the shop sells. Papers (``QUILL``) and eraser packs
cost ink coins; coin packs are store products, named by their SKU."""

QUILL = "QUILL"
ERASERS = "ERASERS"
COINS = "COINS"
FREE_QUILL = "quill-white"
ERASERS_ITEM = "erasers-2"
ERASERS_PER_PACK = 2


def _item(id, name, kind, price, sku, colour):
    # ShopItemDto(id, name, kind, priceCoins, sku, colour)
    return {"id": id, "name": name, "kind": kind, "priceCoins": price, "sku": sku, "colour": colour}


ITEMS = [
    _item(FREE_QUILL, "White Bond", QUILL, 0, None, "#f7f4ec"),
    _item("quill-kraft", "Kraft", QUILL, 150, None, "#c49a6c"),
    _item("quill-newsprint", "Newsprint", QUILL, 250, None, "#d9d6cf"),
    _item("quill-origami-red", "Origami Red", QUILL, 400, None, "#d7263d"),
    _item("quill-blueprint", "Blueprint", QUILL, 600, None, "#1f4e8c"),
    _item("quill-gold-foil", "Gold Foil", QUILL, 1200, None, "#d4af37"),
    _item(ERASERS_ITEM, "Two Spare Erasers", ERASERS, 40, None, None),
    _item("coins-small", "Pocket of Ink", COINS, 0, "papercut.coins.small", None),
    _item("coins-large", "Inkwell", COINS, 0, "papercut.coins.large", None),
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
    if item["sku"] == "papercut.coins.small":
        return 500
    if item["sku"] == "papercut.coins.large":
        return 3000
    return 0
