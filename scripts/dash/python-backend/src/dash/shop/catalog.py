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
changes the physics, so a purchase can never decide a race.

The ``sku`` of a real-money item must match the product id configured in
App Store Connect and the Play Console.
"""
GEMS = "gems"
OUTFIT = "outfit"
RUNNER = "runner"
EMOTES = "emotes"
PASS = "pass"

DEFAULT_OUTFIT = "trail-spark"
FREE_RUNNER = "runner-dash"
DEFAULT_EMOTES = "emotes-classic"
GOLD_PASS = "gold-pass"


def _item(id, name, kind, price_coins, price_gems, sku):
    """A ``ShopItemDto``, its keys in the record's order."""
    return {"id": id, "name": name, "kind": kind, "priceCoins": price_coins, "priceGems": price_gems,
            "sku": sku}


ITEMS = [
    _item("gems-80", "Pouch of 80 gems", GEMS, 0, 0, "dash.gems_80"),
    _item("gems-500", "Crate of 500 gems", GEMS, 0, 0, "dash.gems_500"),
    _item(GOLD_PASS, "Gold Pass: the golden trail", PASS, 0, 0, "dash.gold_pass"),
    _item("runner-nova", "Nova, the runner", RUNNER, 500, 0, ""),
    _item("runner-kite", "Kite, the runner", RUNNER, 0, 60, ""),
    _item("trail-neon", "Neon trail", OUTFIT, 400, 0, ""),
    _item("trail-comet", "Comet trail", OUTFIT, 0, 40, ""),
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


def outfit_of(item_id):
    """The trail an owned item unlocks, or None."""
    if item_id == GOLD_PASS:
        return "trail-gold"
    return item_id if item_id.startswith("trail-") else None


def is_runner(id):
    """Whether ``id`` names a runner: the free one, or one the shop sells."""
    if id == FREE_RUNNER:
        return True
    i = item(id)
    return i is not None and i["kind"] == RUNNER
