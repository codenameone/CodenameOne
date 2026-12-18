"""Dash: an endless runner with races, a level forge and a live-ops
console, written in Python on Codename One.

Where things are:

- ``dash.run`` -- the game on screen: the 3D view, the runners, the city,
  the drivers that step a solo run, a replay or a race, and the sounds.
- ``dash.ui`` -- every screen around a run: home, levels, scores, history,
  the shop, the lobby, friends and crews.
- ``dash.forge`` -- making and sharing packs of levels.
- ``dash.admin`` -- the console for players flagged, live races, reports,
  pipelines and promotion.
- ``dash.engage`` -- analytics, ads, the store, pushes and invitations.
- ``dash.net`` -- the session, the REST clients generated from ``shared``
  and the game link races run over.

The rules of the game, the server and the contract between them
(``shared``, ``backend``) are Java, the same modules as the Java edition.
"""
from java.com.codename1.appreview import AppReview

from dash import appconfig
from dash.engage import ads, friends, notifications, store, telemetry
from dash.net import session
from dash.run import sfx
from dash.ui import nav, settingsform


def main():
    settingsform.apply()
    sfx.load()
    telemetry.start()
    ads.start()
    store.install()
    AppReview.getInstance().setMinimumLaunches(5).setMinimumDaysInstalled(3) \
        .setDaysBetweenPrompts(30).registerSession()
    session.start(appconfig.serverUrl())
    nav.launch()


def start():
    """The app came to the front (the entry class calls this)."""
    notifications.start()
    friends.start()


def stop():
    """The app went to the back: the last sure moment to send the usage
    reports gathered since the last batch."""
    telemetry.flush()


main()
