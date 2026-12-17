"""Papercut: a twin-stick arena shooter on a sheet of notebook paper,
written in Python on Codename One.

Where things are:

- ``papercut.play`` -- the game: ``arena`` is the whole simulation, with no
  UI in it, and ``arenaview`` draws it as cut paper with
  ``com.codename1.gaming`` and reads the thumbs, keys and gamepad.
- ``papercut.ui`` -- every other screen, ordinary widgets that
  ``css/theme.css`` dresses as paper on a desk.
- ``papercut.net`` -- the session and the REST clients generated from ``shared``.
- ``papercut.engage`` -- the store, ads and push.
- ``papercut.admin`` -- the console, for an account with the ADMIN role.

The server and the contract it shares with this app (``shared``) are Java,
the same modules as the Java edition of this template.
"""
from java.com.codename1.impl import CodenameOneImplementation
from java.com.codename1.payment import PurchaseCallback

from papercut import appconfig
from papercut.engage import ads, notifications, store
from papercut.net import session
from papercut.play import sfx
from papercut.ui import nav, ui


class Purchases(PurchaseCallback):
    """What the platform store reports back about a purchase."""

    def itemPurchased(self, sku):
        store.purchased(sku)

    def itemPurchaseError(self, sku, errorMessage):
        ui.toast("The purchase did not go through: " + errorMessage)

    def itemRefunded(self, sku):
        # The server hears about refunds from the store itself.
        pass

    def subscriptionStarted(self, sku):
        store.purchased(sku)

    def subscriptionCanceled(self, sku):
        # Papercut sells no subscriptions.
        pass

    def paymentFailed(self, paymentCode, failureReason):
        # Not used: purchases go through the platform store.
        pass

    def paymentSucceeded(self, paymentCode, amount, currency):
        # Not used: purchases go through the platform store.
        pass


def main():
    CodenameOneImplementation.setPurchaseCallback(Purchases())
    ui.desktopFonts()
    sfx.load()
    ads.start()
    session.start(appconfig.serverUrl())
    nav.launch()


def start():
    """Each time the app comes to the foreground (the entry class calls it,
    the first time just after main): asking for the push token again, which
    the platform answers at once when nothing changed."""
    notifications.start()


main()
