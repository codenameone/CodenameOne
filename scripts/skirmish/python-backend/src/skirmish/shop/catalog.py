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
"""``Catalog``: everything the shop sells. Cosmetic only: nothing here
changes the physics, so a purchase can never decide a match.

The ``sku`` of a real-money item must match the product id configured in
App Store Connect and the Play Console.
"""
GEMS = "gems"
ARENA = "arena"
EMOTES = "emotes"
PASS = "pass"

DEFAULT_ARENA = "arena-meadow"
DEFAULT_EMOTES = "emotes-classic"
ROYAL_PASS = "royal-pass"


def _item(id, name, kind, price_coins, price_gems, sku):
    """A ``ShopItemDto``, its keys in the record's order."""
    return {"id": id, "name": name, "kind": kind, "priceCoins": price_coins, "priceGems": price_gems,
            "sku": sku}


ITEMS = [
    _item("gems-80", "Pouch of 80 gems", GEMS, 0, 0, "skirmish.gems_80"),
    _item("gems-500", "Chest of 500 gems", GEMS, 0, 0, "skirmish.gems_500"),
    _item(ROYAL_PASS, "Royal Pass: the golden arena", PASS, 0, 0, "skirmish.royal_pass"),
    _item("arena-desert", "Desert arena", ARENA, 500, 0, ""),
    _item("arena-frost", "Frost arena", ARENA, 0, 60, ""),
    _item("emotes-taunt", "Taunt emotes", EMOTES, 0, 30, ""),
]


def items():
    return [dict(i) for i in ITEMS]


def item(id):
    for i in ITEMS:
        if i["id"] == id:
            return i
    return None


def by_sku(sku):
    for i in ITEMS:
        if len(i["sku"]) > 0 and i["sku"] == sku:
            return i
    return None


def gems(item):
    """Gems a gem pack grants."""
    if item["id"] == "gems-80":
        return 80
    if item["id"] == "gems-500":
        return 500
    return 0


def arena_of(item_id):
    """The arena skin an owned item unlocks, or None."""
    if item_id == ROYAL_PASS:
        return "arena-royal"
    return item_id if item_id.startswith("arena-") else None
