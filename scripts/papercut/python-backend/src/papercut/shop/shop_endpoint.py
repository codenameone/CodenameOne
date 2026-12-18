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
"""``ShopEndpoint``: ``ShopApi``'s routes."""
from flask import Blueprint

from papercut.shop import catalog, shop
from papercut.web import body, caller, endpoint, string

bp = Blueprint("shop", __name__)

HOUR = 3600


@bp.route("/api/shop", methods=["GET"])
@endpoint()
def items(s):
    return catalog.items()


@bp.route("/api/wallet", methods=["GET"])
@endpoint()
def wallet(s):
    return shop.wallet(s, caller())


@bp.route("/api/shop/buy", methods=["POST"])
@endpoint()
def buy(s):
    return shop.buy(s, caller(), string(body(), "itemId"))


@bp.route("/api/shop/equip", methods=["POST"])
@endpoint()
def equip(s):
    return shop.equip(s, caller(), string(body(), "quill"))


@bp.route("/api/shop/receipt", methods=["POST"])
@endpoint(limit=(60, HOUR, "principal"))
def receipt(s):
    return shop.receipt(s, caller(), body())


@bp.route("/api/shop/ad-reward", methods=["POST"])
@endpoint(limit=(30, HOUR, "principal"))
def ad_reward(s):
    return shop.ad_reward(s, caller(), string(body(), "nonce"))


@bp.route("/api/shop/use-erasers", methods=["POST"])
@endpoint()
def use_erasers(s):
    return shop.use_erasers(s, caller())
