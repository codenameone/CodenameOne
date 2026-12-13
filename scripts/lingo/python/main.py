"""Lingo: learn a language by speaking it -- courses, an AI tutor, live
classes -- written in Python on Codename One. It opens on whatever the
stored session allows: the mode the user was last in when they are still
signed in, the welcome screen when not.

Where things are:

- ``lingo.net`` -- the session, and the typed clients generated from the
  contracts in the ``shared`` module. Nothing else in the app builds a URL.
- ``lingo.live`` -- the WebSocket the server pushes changes down, and the
  WebRTC live classroom.
- ``lingo.notify`` -- push notifications, for a phone that is not looking.
- ``lingo.ui`` -- shared screens; ``lingo.learn`` -- the learner's tabs,
  lessons, rewards and certificates; ``lingo.studio`` -- the creator's
  courses and classes.
- ``lingo.ai`` -- the tutor engines and how one is chosen; ``lingo.speech``
  -- listening, speaking and scoring pronunciation.
- ``lingo.prefs`` -- what the user chose in Settings.
- ``lingo.telemetry`` -- what is reported about how the app is used, once
  the user has agreed to it.

The server and the contract it shares with this app are Java, the same
modules as the Java edition of this template.
"""
from lingo import appconfig, telemetry
from lingo.net import account, session
from lingo.notify import notifications
from lingo.ui import lang, look, nav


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
    """Each time the app comes to the foreground (the entry class calls it,
    the first time just after main): asking for the push token again, which
    the platform answers at once when nothing changed."""
    notifications.start()


def stop():
    """The app is put away: the last sure moment to send the usage reports
    gathered since the last batch."""
    telemetry.flush()


main()
