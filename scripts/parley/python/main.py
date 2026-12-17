"""Parley: an end-to-end encrypted messenger, written in Python on Codename One.

Where things are:

- ``parley.crypto`` -- the end-to-end protocol: device keys, X3DH, the Double
  Ratchet, safety numbers, and the encrypted vault everything local lives in.
- ``parley.chat`` -- sending and receiving: the per-device fan-out, sync,
  receipts, typing, attachments and calls.
- ``parley.store`` -- the conversations and their history on this device.
- ``parley.net`` -- the session, and the typed clients generated from the
  contracts in the ``shared`` module. Nothing else in the app builds a URL.
- ``parley.live`` -- the WebSocket the server pushes envelopes and signalling down.
- ``parley.notify`` -- push notifications: content-free wake-ups.
- ``parley.ui``, ``parley.admin`` -- the screens.
- ``parley.prefs`` -- what the user chose in Settings that stays on this device.
- ``parley.telemetry`` -- what is reported about how the app is used, once the
  user has agreed to it. Never what anybody wrote.

The server and the contract it shares with this app (``shared``) are Java,
the same modules as the Java edition of this template.
"""
from parley import appconfig, telemetry
from parley.chat import messenger
from parley.net import account, session
from parley.notify import notifications
from parley.ui import lang, look, nav, privacy


def main():
    # Before the first screen is built: a screen keeps the look and the
    # words it was built with.
    look.apply()
    lang.apply()
    telemetry.start()
    session.start(appconfig.serverUrl())
    account.start()
    nav.launch()


def start():
    """Coming back to the app: the push token is asked for again, anything
    that arrived while away is fetched, and the app lock asks again."""
    notifications.start()
    privacy.resumed()
    messenger.sync()


def stop():
    """The app is put away: the last sure moment to send the usage reports
    gathered since the last batch, and to cover the screen if asked."""
    telemetry.flush()
    privacy.paused()


def destroy():
    pass


main()
