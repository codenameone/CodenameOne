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
"""``ReceiptValidator``, its three kinds and ``Services.receipts``: who
confirms a purchase. The server grants nothing on the app's word: a
modified client can claim any purchase it likes.

``papercut.iap.provider`` is one of:

- ``store``: receipts are checked with Apple (``papercut.iap.apple.secret``,
  ``papercut.iap.apple.bundle``) and Google Play (``papercut.iap.google.package``
  and ``papercut.iap.google.token``). A store with no settings refuses its
  receipts; the other keeps working.
- ``simulated``: every receipt is accepted, on a development profile only.

Unset, it is ``simulated`` on a development profile and ``store`` otherwise.
Settings that are wrong leave the server running and every purchase
answered 503, with the reason logged at start-up.

The stores are called with the Codename One backend's ``Web`` client, the
one the Java server's ``StoreReceipts`` uses.
"""
import json
import sys

from java.com.codename1.backend import Web

from papercut import config
from papercut.web import Status

APPLE_PRODUCTION = "https://buy.itunes.apple.com/verifyReceipt"
APPLE_SANDBOX = "https://sandbox.itunes.apple.com/verifyReceipt"
GOOGLE = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/"


class Simulated:
    """Development and tests: accepts the receipts the simulator's store
    produces, which carry no signature to check."""

    def verify(self, store, sku, transaction_id, receipt):
        if not transaction_id or sku is None:
            return None
        return "sim:" + transaction_id


class Misconfigured:
    """Stands in when the store settings are missing, so the server still
    starts and says what is wrong instead of granting purchases it cannot
    check."""

    def __init__(self, problem):
        self.problem = problem
        sys.stderr.write("[config] " + problem + "\n")

    def verify(self, store, sku, transaction_id, receipt):
        raise Status(503, "Purchases are not available right now")


def _json(result):
    try:
        out = json.loads(str(result.getBodyAsString()))
    except ValueError:
        return {}
    return out if isinstance(out, dict) else {}


def _status(answer):
    s = answer.get("status")
    return s if isinstance(s, int) and not isinstance(s, bool) else None


def path_safe(s):
    """Whether a client-supplied SKU or token can go into a URL path as it
    is: only the characters Play uses, and no ``..``."""
    if s is None or len(s) == 0 or len(s) > 512:
        return False
    for c in s:
        if not ("a" <= c <= "z" or "A" <= c <= "Z" or "0" <= c <= "9" or c in "._-"):
            return False
    return ".." not in s


class Store:
    """Verifies receipts with the stores themselves.

    - Apple: the receipt is posted to ``verifyReceipt`` with the app's shared
      secret; a sandbox receipt (status 21007) is retried against the
      sandbox.
    - Google Play: the purchase token is checked with the Play Developer
      API, authorized by an OAuth access token for a service account with
      the "View financial data" permission (``papercut.iap.google.token``).
    """

    def __init__(self, apple_secret, apple_bundle, google_package, google_token):
        self.apple_secret = apple_secret
        self.apple_bundle = apple_bundle
        self.google_package = google_package
        self.google_token = google_token
        # Where the stores are, replaced only by the tests.
        self.apple_production = APPLE_PRODUCTION
        self.apple_sandbox = APPLE_SANDBOX
        self.google = GOOGLE

    def verify(self, store, sku, transaction_id, receipt):
        if store == "itunes":
            return self._apple(sku, transaction_id, receipt)
        if store == "play":
            return self._google(sku, receipt)
        return None

    def _apple(self, sku, transaction_id, receipt):
        if not self.apple_secret:
            return None
        body = json.dumps({"receipt-data": receipt, "password": self.apple_secret,
                           "exclude-old-transactions": True}, separators=(",", ":"))
        answer = _json(Web.postJson(self.apple_production, body, None))
        if _status(answer) == 21007:
            answer = _json(Web.postJson(self.apple_sandbox, body, None))
        if _status(answer) != 0:
            return None
        r = answer.get("receipt")
        # A receipt is only good for the app it was issued to.
        if not isinstance(r, dict) or r.get("bundle_id") != self.apple_bundle:
            return None
        in_app = r.get("in_app")
        if not isinstance(in_app, list):
            return None
        for t in in_app:
            if isinstance(t, dict) and t.get("product_id") == sku and transaction_id is not None \
                    and t.get("transaction_id") == transaction_id:
                return "itunes:" + transaction_id
        return None

    def _google(self, sku, purchase_token):
        if not self.google_token or not self.google_package or purchase_token is None:
            return None
        # The token and the SKU come from the client: anything but the
        # characters Play uses would change which resource the request reads.
        if not path_safe(sku) or not path_safe(purchase_token):
            return None
        url = self.google + self.google_package + "/purchases/products/" + sku + "/tokens/" + purchase_token
        answer = Web.getJson(url, self.google_token)
        if not answer.isSuccess():
            return None
        purchase = _json(answer)
        state = purchase.get("purchaseState")
        order = purchase.get("orderId")
        if not isinstance(state, int) or isinstance(state, bool) or state != 0 or not isinstance(order, str):
            return None
        return "play:" + order


def _choose():
    chosen = config.get("papercut.iap.provider", "").strip()
    kind = chosen if chosen else ("simulated" if config.is_development() else "store")
    if kind.lower() == "simulated":
        if not config.is_development():
            return Misconfigured("papercut.iap.provider=simulated grants every purchase for free and is refused on "
                                 "the '" + config.profile() + "' profile; set it to store")
        return Simulated()
    if kind.lower() != "store":
        return Misconfigured("papercut.iap.provider is '" + kind + "', which is neither store nor simulated")
    apple_secret = config.get("papercut.iap.apple.secret", "").strip()
    apple_bundle = config.get("papercut.iap.apple.bundle", "").strip()
    google_package = config.get("papercut.iap.google.package", "").strip()
    google_token = config.get("papercut.iap.google.token", "").strip()
    if not apple_secret and (not google_package or not google_token):
        return Misconfigured("in-app purchases are not configured; set papercut.iap.apple.secret, or "
                             "papercut.iap.google.package and papercut.iap.google.token")
    if apple_secret and not apple_bundle:
        # Without it, a genuine receipt from any other app could buy coins.
        return Misconfigured("papercut.iap.apple.secret is set without papercut.iap.apple.bundle, the bundle id "
                             "receipts must belong to")
    return Store(apple_secret, apple_bundle, google_package, google_token)


_validator = []


def validator():
    """The validator the settings pick, made once."""
    if not _validator:
        _validator.append(_choose())
    return _validator[0]


def use(v):
    """Replaces the validator; for the tests."""
    del _validator[:]
    _validator.append(v)


def verify(store, sku, transaction_id, receipt):
    """The store's transaction id when ``receipt`` proves a purchase of
    ``sku``, or None when it does not."""
    return validator().verify(store, sku, transaction_id, receipt)
