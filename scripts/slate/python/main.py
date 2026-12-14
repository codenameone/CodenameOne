"""Slate: appointment booking for a business with clients, providers and an
owner, written in Python on Codename One.

Where things are:

- ``slate.net`` -- the session, and the typed clients generated from the
  contracts in ``shared``. Nothing else builds a URL.
- ``slate.live`` -- the WebSocket the server pushes changes down.
- ``slate.notify`` -- push notifications, for a phone that is not looking.
- ``slate.ui`` -- sign-in, settings and the pieces every screen is built from.
- ``slate.client`` -- the services, the slot picker, holds, appointments and
  the waiting list.
- ``slate.calendar`` -- the phone's own calendars: busy times and added events.
- ``slate.provider``, ``slate.owner`` -- the provider's schedule and calendars,
  and the owner's dashboard, catalogue and booking rules.
- ``slate.pay`` -- saved cards.

The server and the contract between them (``shared``, ``backend``) are Java,
the same modules as the Java edition.
"""
from slate import appconfig, telemetry
from slate.client import reminders
from slate.net import account, session
from slate.notify import notifications
from slate.pay import cardform
from slate.ui import lang, layouts, look, nav


def main():
    # Before the first screen is built: a screen keeps the look and the
    # words it was built with.
    look.apply()
    lang.apply()
    layouts.desktopWindow()
    telemetry.start()
    session.start(appconfig.serverUrl())
    account.start()
    nav.launch()


def start():
    """Coming back to the app is how a card added on the payment provider's
    page is noticed, and when the calendar events this app added are brought
    in line with the bookings."""
    cardform.resumed()
    notifications.start()
    reminders.resumed()


def stop():
    """The app is put away, which is the last sure moment to send the usage
    reports gathered since the last batch."""
    telemetry.flush()


def destroy():
    pass


main()
