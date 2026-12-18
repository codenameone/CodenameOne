"""Fieldline: field service for a crew and the people who dispatch it,
written in Python on Codename One.

Where things are:

- ``fieldline.field`` -- the technician's day: the route, each job, the
  sign-off, time off and the assistant.
- ``fieldline.dispatch`` -- the dispatcher's board and the back office:
  the plan, the optimizer's runs, intake, staffing, the crew and the rules.
- ``fieldline.map`` -- the map, the position and the route drawn on it.
- ``fieldline.ui`` -- the shared widgets, the look, the words and the
  screens around signing in and settings.
- ``fieldline.net`` -- the session and the REST clients generated from
  ``shared``; ``fieldline.live`` the server's live channel.

``lifecycle`` holds what the app does each time it comes to the front or
goes to the back. The server and the contract it shares with this app
(``shared``) are Java, the same modules as the Java edition of this template.
"""
import lifecycle

from fieldline import appconfig, telemetry
from fieldline.net import account, session
from fieldline.ui import lang, look, nav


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
    """The app came to the front (the entry class calls this)."""
    lifecycle.start()


def stop():
    """The app went to the back (the entry class calls this)."""
    lifecycle.stop()


main()
