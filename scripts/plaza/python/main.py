"""Plaza: a social network any shape of community can be built on, written in
Python on Codename One.

Where things are:

- ``plaza.net`` -- the session, and the typed clients generated from the
  contracts in the ``shared`` module. Nothing else builds a URL.
- ``plaza.live`` -- the WebSocket the server pushes changes down.
- ``plaza.notify`` -- push notifications, for a phone that is not looking.
- ``plaza.feed`` -- the feed, posts, the composer and profiles, all drawn from
  the network's settings the server publishes.
- ``plaza.ui``, ``plaza.admin`` -- the shared screens and the console.

The contract and the server (``shared``, ``backend``) are Java, the same
modules as the Java edition.
"""
from plaza import appconfig, telemetry
from plaza.net import account, session
from plaza.notify import notifications
from plaza.ui import lang, look, nav


def main():
    # Before the first screen is built: a screen keeps the look and the words it
    # was built with.
    look.apply()
    lang.apply()
    telemetry.start()
    session.start(appconfig.serverUrl())
    account.start()
    nav.launch()


def start():
    """The app came to the front (the entry class calls this): the moment it
    asks for its push token."""
    notifications.start()


def stop():
    """The app went to the back: the last sure moment to send the usage
    reports gathered since the last batch."""
    telemetry.flush()


main()
