"""In-app purchases, through ``com.codename1.payment``.

The store takes the money; the game's server grants what was bought. A
purchase the device reports is sent to the server as a receipt, the server
asks Apple or Google whether it is real, and only then adds the coins --
once, however many times the receipt arrives. A client that claims a
purchase it did not make gets nothing.

The main class implements ``PurchaseCallback``, which is how Codename One
reports a finished purchase; it calls ``purchased``.
"""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.io import Log
from java.com.codename1.payment import Purchase, Receipt
from java.com.codename1.ui import CN
from java.com.codenameone.examples.tells.api import ReceiptDto

from tells.net import api

# Told about the wallet after the server granted a purchase: a function taking
# the WalletDto (the Java edition's Store.Granted).
_listener = None


def listen(granted):
    global _listener
    _listener = granted


def available():
    """Whether a real store takes the money. The simulator's own store stands
    in for one only when the app's main class is running to hear back, so
    here the simulator takes the simulated-receipt path instead, which
    exercises the same server validation."""
    p = Purchase.getInAppPurchase()
    return not CN.isSimulator() and p is not None and p.isManagedPaymentSupported()


def price(sku):
    """The store's own price for ``sku``, in the player's currency, or None
    where there is no store to ask (the simulator) or it has not said."""
    if not available():
        return None
    products = Purchase.getInAppPurchase().getProducts([sku])
    if products is None or len(products) == 0 or products[0] is None:
        return None
    p = products[0].getLocalizedPrice()
    return None if p is None or len(p) == 0 else p


def buy(sku):
    """Starts buying ``sku`` from the platform's store. In the simulator the
    purchase completes at once with a simulated receipt, which the server
    accepts on its development profiles only."""
    if available():
        Purchase.getInAppPurchase().purchase(sku)
    else:
        _redeem(ReceiptDto(Receipt.STORE_CODE_SIMULATOR, sku, "sim-" + str(int(time.time() * 1000)), ""))


def purchased(sku):
    """From ``PurchaseCallback.itemPurchased``: finds the store's receipt and
    sends it to the server."""
    p = Purchase.getInAppPurchase()
    if p is None:
        return
    receipts = p.getReceipts(sku)
    if receipts is None or len(receipts) == 0:
        return
    r = receipts[len(receipts) - 1]
    _redeem(ReceiptDto(r.getStoreCode(), sku, r.getTransactionId(), r.getOrderData()))


def resend():
    """Sends every receipt the store still holds. The server grants each only
    once, so this is safe to repeat; it picks up a purchase whose first
    report was lost when the app was killed mid-way."""
    p = Purchase.getInAppPurchase()
    if p is None or not available():
        return
    all_ = p.getReceipts()
    for i in range(all_.size()):
        r = all_.get(i)
        _redeem(ReceiptDto(r.getStoreCode(), r.getSku(), r.getTransactionId(), r.getOrderData()))


def _redeem(receipt):
    def granted(wallet):
        # Read once: the shop clears the listener when it is left.
        l = _listener
        if l is not None:
            CN.callSerially(lambda: l(wallet))

    api.shop().receipt(receipt, Net.to(granted, lambda status, message: Log.p(
        "Receipt refused: " + str(status) + " " + str(message))))
