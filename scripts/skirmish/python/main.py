"""Skirmish: a card-battle game with a deck builder, a content forge, online
play and an operator's console, written in Python on Codename One.

It opens on whatever the stored session allows -- home, the admin console, or
a challenge link it was opened with -- and on the sign-in screen otherwise.

Where things are:

- ``skirmish.battle`` -- the arena, drawn with ``com.codename1.gaming``, and
  the drivers that feed it: practice, online, replay, mission and tutorial.
- ``skirmish.ui`` -- every other screen, built from ordinary widgets that
  ``theme.css`` dresses as a game.
- ``skirmish.forge`` -- making and sharing packs of cards, arenas, missions
  and campaigns.
- ``skirmish.admin`` -- the operator's console.
- ``skirmish.engage`` -- analytics, ads, the store, pushes and invitations.
- ``skirmish.net`` -- the session, the REST clients generated from
  ``shared`` and the game socket.

The rules of the game, the server and the contract between them (``shared``,
``backend``) are Java, the same modules as the Java edition.
"""
from java.com.codename1.appreview import AppReview

from skirmish import appconfig
from skirmish.battle import sfx
from skirmish.engage import ads, friends, notifications, store, telemetry
from skirmish.net import session
from skirmish.ui import nav, settingsform


def main():
    settingsform.apply()
    sfx.load()
    telemetry.start()
    ads.start()
    store.install()
    # The store's own rating prompt, asked only of a player who has come
    # back: five launches over three days, and never twice in a month.
    # The result screen asks after a win, the moment a player is happiest.
    AppReview.getInstance().setMinimumLaunches(5).setMinimumDaysInstalled(3) \
        .setDaysBetweenPrompts(30).registerSession()
    tour = appconfig.tourRequested()
    session.start(appconfig.serverUrl())
    nav.launch()
    if tour:
        from skirmish.ui import tour as walkthrough
        walkthrough.start()


def start():
    """The app came to the front (the entry class calls this)."""
    notifications.start()
    friends.start()


def stop():
    """The app went to the back: the last sure moment to send the usage
    reports gathered since the last batch."""
    telemetry.flush()


main()
