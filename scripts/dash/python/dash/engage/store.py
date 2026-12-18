"""In-app purchases. The store answers the device; the server checks the
receipt with the store and only then credits the wallet, so a purchase is
never granted on the client's word.

Where there is no store -- the simulator, a browser -- buying sends a
simulator receipt, which the server accepts only with its test profile.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.impl import CodenameOneImplementation
from java.com.codename1.io import Log
from java.com.codename1.payment import Purchase, PurchaseCallback, Receipt
from java.com.codename1.ui import CN
from java.com.codenameone.examples.dash.api import ReceiptDto
from java.java.lang import System

from dash.engage import telemetry
from dash.net import api

_state = {"listener": None}


class _Callback(PurchaseCallback):
    """How the store reports a finished purchase. The Java edition's main class
    is this callback; the Python edition's entry class is generated, so the
    callback is installed here instead."""

    def itemPurchased(self, sku):
        purchased(sku)

    def itemPurchaseError(self, sku, errorMessage):
        from dash.ui import ui
        ui.toast("The purchase did not go through: " + str(errorMessage))

    def itemRefunded(self, sku):
        # The server hears about refunds from the store itself.
        pass

    def subscriptionStarted(self, sku):
        purchased(sku)

    def subscriptionCanceled(self, sku):
        pass

    def paymentFailed(self, paymentCode, failureReason):
        pass

    def paymentSucceeded(self, paymentCode, amount, currency):
        pass


def install():
    CodenameOneImplementation.setPurchaseCallback(_Callback())


def listen(granted):
    """``granted(wallet)`` hears the wallet after a purchase is credited."""
    _state["listener"] = granted


def available():
    p = Purchase.getInAppPurchase()
    return not CN.isSimulator() and p is not None and p.isManagedPaymentSupported()


def price(sku):
    """The store's localized price, or None where there is no store."""
    if not available():
        return None
    products = Purchase.getInAppPurchase().getProducts([sku])
    if products is None or len(products) == 0 or products[0] is None:
        return None
    p = products[0].getLocalizedPrice()
    return p or None


def buy(sku):
    if available():
        Purchase.getInAppPurchase().purchase(sku)
    else:
        _redeem(ReceiptDto(Receipt.STORE_CODE_SIMULATOR, sku, "sim-" + str(System.currentTimeMillis()), ""))


def purchased(sku):
    telemetry.purchase(sku)
    p = Purchase.getInAppPurchase()
    if p is None:
        return
    receipts = p.getReceipts(sku)
    if receipts is None or len(receipts) == 0:
        return
    r = receipts[len(receipts) - 1]
    _redeem(ReceiptDto(r.getStoreCode(), sku, r.getTransactionId(), r.getOrderData()))


def resend():
    """Sends every receipt the store still holds: a purchase whose credit was
    lost to a dropped connection is credited at the next start. The server
    ignores a transaction it has already credited."""
    p = Purchase.getInAppPurchase()
    if p is None or not available():
        return
    for r in p.getReceipts():
        _redeem(ReceiptDto(r.getStoreCode(), r.getSku(), r.getTransactionId(), r.getOrderData()))


def _redeem(receipt):
    def ok(wallet):
        listener = _state["listener"]
        if listener is not None:
            CN.callSerially(lambda: listener(wallet))

    api.shop().receipt(receipt, Net.to(ok, lambda status, message: Log.p(
        "Receipt refused: " + str(status) + " " + str(message))))
