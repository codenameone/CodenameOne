"""Where the game goes between screens, in one place."""
from java.com.codename1.ui import CN

from tells import appconfig
from tells.net import session

_wantDaily = False


def launch():
    """The first screen is always the page with the menu on it: nobody has to
    sign in to play. A stored session is picked up behind it, quietly."""
    global _wantDaily
    _wantDaily = appconfig.openedForDaily()
    session.onSignedOut(lambda: CN.callSerially(home))
    session.restore(lambda: CN.callSerially(enter), lambda: CN.callSerially(home),
                    lambda: CN.callSerially(home))


def enter():
    """Signed in, from a stored session or the sign-in screen. An admin who
    was last in the console goes back there."""
    global _wantDaily
    from tells.engage import notifications, store
    notifications.signedIn()
    store.resend()
    if _wantDaily:
        _wantDaily = False
        daily()
        return
    user = session.user()
    if user is not None and user.admin() and appconfig.mode(user.username()) == "admin":
        adminConsole()
        return
    home()


def signedIn():
    enter()


def home():
    if session.user() is not None:
        appconfig.setMode("player", session.user().username())
    from tells.ui.homeform import HomeForm
    HomeForm().show()


def joinTable(code):
    """A friend's private table, from an invitation."""
    from tells.ui import onlineform
    onlineform.friends(code)


def daily():
    """The daily table: the server deals the seed when it can, so every
    player sees the same cards."""
    from tells.play import table
    from tells.ui import runs
    runs.play(table.DAILY)


def adminConsole():
    appconfig.setMode("admin", session.user().username())
    from tells.admin import adminconsole
    adminconsole.show()


def signOut():
    from tells.engage import notifications
    notifications.signingOut(lambda: session.signOut(lambda: CN.callSerially(home)))
