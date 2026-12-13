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
"""``ReceiptValidator`` and ``Services.receipts``: who confirms a purchase.

``ledge.iap.provider=simulated`` (the dev and test profiles) confirms any
receipt with a transaction id, and is refused on any other profile, as in
the Java server. ``store`` -- checking receipts with Apple and Google
(``StoreReceipts``) -- is not ported yet: this server answers 503
"Purchases are not available right now" for it, as the Java one does when
the store is not configured.
"""
import sys

from ledge import config
from ledge.web import Status


def _problem():
    chosen = config.get("ledge.iap.provider", "").strip()
    kind = chosen if chosen else ("simulated" if config.is_development() else "store")
    if kind.lower() == "simulated":
        if not config.is_development():
            return ("ledge.iap.provider=simulated grants every purchase for free and is refused on the '"
                    + config.profile() + "' profile; set it to store")
        return None
    if kind.lower() != "store":
        return "ledge.iap.provider is '" + kind + "', which is neither store nor simulated"
    return "ledge.iap.provider=store is not available in the Python server yet"


def verify(store, sku, transaction_id, receipt):
    """The confirmed transaction's key, or None when the store refused it."""
    problem = _problem()
    if problem is not None:
        sys.stderr.write("[config] " + problem + "\n")
        raise Status(503, "Purchases are not available right now")
    if not transaction_id or sku is None:
        return None
    return "sim:" + transaction_id
