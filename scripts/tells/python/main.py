"""Tells: a Texas Hold'em battle royale played for coins, with a trainer
that reads your poker face through the front camera, written in Python on
Codename One.

Where things are:

- ``tells.play`` -- the table: ``tableview`` draws it in 3D with
  ``com.codename1.gaming``, ``table`` is the hand being played, and the
  drivers deal it locally or from the server.
- ``tells.trainer`` -- the camera feed and the analyzer that grades your face.
- ``tells.ui`` -- every other screen, ordinary widgets that
  ``css/theme.css`` dresses for a dark card room.
- ``tells.net`` -- the session, the REST clients generated from ``shared``
  and the table socket.
- ``tells.engage`` -- the store, ads and push.
- ``tells.admin`` -- the console, for an account with the ADMIN role.

The server and the contract it shares with this app (``shared``: the REST
API and the poker rules) are Java, the same modules as the Java edition of
this template.
"""
from java.com.codename1.impl import CodenameOneImplementation
from java.com.codename1.payment import PurchaseCallback

from tells import appconfig
from tells.engage import ads, notifications, store
from tells.net import session
from tells.play import sfx
from tells.ui import nav, ui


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
        # Tells sells no subscriptions.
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
