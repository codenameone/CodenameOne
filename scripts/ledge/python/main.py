"""Ledge: a platformer, written in Python on Codename One.

Five worlds of hand-built levels, a daily challenge, and boards the server
checks by replaying every run.

Where things are:

- ``ledge.play`` -- the game on screen: ``LedgeView`` is a
  ``com.codename1.gaming.platformer.view.PlatformView`` over the core
  simulation, ``ledgeart`` maps the generated art onto it, and the HUD and
  sound sit beside them. The rules are not here: they are the core
  ``com.codename1.gaming.platformer`` package, which the server runs too.
- ``ledge.ui`` -- every other screen, ordinary widgets that
  ``css/theme.css`` dresses as the game.
- ``ledge.net`` -- the session and the REST clients generated from ``shared``.
- ``ledge.engage`` -- the store, ads and push.
- ``ledge.admin`` -- the console, for an account with the ADMIN role.

The server and the contract it shares with this app (``shared``) are Java,
the same modules as the Java edition of this template.
"""
from java.com.codename1.impl import CodenameOneImplementation
from java.com.codename1.payment import PurchaseCallback

from ledge import appconfig
from ledge.engage import ads, notifications, store
from ledge.net import session
from ledge.play import sfx
from ledge.ui import nav, ui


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
        # Ledge sells no subscriptions.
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
