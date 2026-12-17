"""Decides which screen the app is on.

The app is two apps in one -- the learner's courses and the creator's studio
-- and which of them a user may enter is the server's decision: it is the
roles on their account, as ``/api/me`` reports them. Each has a home screen
of its own. Hiding a mode here is a courtesy and not the protection; the
server refuses a creator's call from anyone without the role, whatever the
app shows."""
from java.com.codename1.ui import CN
from java.com.codename1.ui.layouts import BorderLayout

from lingo import appconfig, prefs, telemetry
from lingo.net import account, session
from lingo.ui import lang, look, ui

LEARN = "learn"
STUDIO = "studio"

# The home screen last built, and the mode it is the home of.
_homeForm = None
_homeMode = ""


def isHome(f):
    """Whether ``f`` is still the home screen, for an answer that arrives
    after the user has gone to another mode or signed out."""
    return f is not None and f == _homeForm


def _expired():
    from lingo.live import livechannel
    from lingo.ui import welcomeform
    livechannel.stop()
    telemetry.signedOut("expired")
    welcomeform.show()


def launch():
    """The first screen: wherever the stored session leads."""
    from lingo.ui import welcomeform
    session.onSignedOut(_expired)
    starting = ui.form("", "Starting")
    starting.getToolbar().hideToolbar()
    starting.show()
    session.restore(enter, welcomeform.show, _unreachable)


def enter():
    """Someone has just signed in, or been found still signed in: their
    account's settings are fetched, applied, and then their home is shown in
    the language and the colours they chose."""
    from lingo.notify import notifications
    # Where this phone is to be sent notifications, now that there is
    # someone to send them to.
    notifications.signedIn()

    def loaded():
        look.apply()
        lang.apply()
        if telemetry.asked():
            home()
        else:
            # Once on a device, before the first screen that would be
            # counted: whether it may be.
            from lingo.ui import consentform
            consentform.show(home)

    account.load(loaded)


def home():
    """Shows the home screen of the mode the user is in."""
    h = build()
    if h is not None:
        h.show()


def refreshed():
    """The account was asked about again: back to the home screen only if the
    mode it opens in is no longer the one on screen."""
    user = session.user()
    if user is None or mode(user) != _homeMode:
        home()


def build():
    """Builds the home screen of the mode the user is in, without showing it.
    None, and the welcome screen showing, when nobody is signed in."""
    global _homeForm, _homeMode
    from lingo.live import livechannel
    user = session.user()
    if user is None:
        from lingo.ui import welcomeform
        welcomeform.show()
        return None
    livechannel.start()
    m = mode(user)
    telemetry.role(m)
    if m == STUDIO:
        from lingo.studio.studiohome import StudioHome
        h = StudioHome()
    else:
        from lingo.learn.learnhome import LearnHome
        h = LearnHome()
    h.start()
    _homeForm = h.form()
    _homeMode = m
    return _homeForm


def mode(user):
    """The mode to open for ``user``: the one they chose last while their
    account still allows it, else the one their account is for."""
    saved = appconfig.mode(session.owner(user.username()))
    desk = user.creator() or user.admin()
    if saved == STUDIO and desk:
        return STUDIO
    if saved == LEARN and user.learner():
        return LEARN
    return LEARN if user.learner() else STUDIO


def switchTo(m):
    """The user chose mode ``m`` from the menu."""
    user = session.user()
    appconfig.setMode(m, "" if user is None else session.owner(user.username()))
    home()


def showLearn():
    """A notification was opened: the learner's day, unless it is on screen
    already."""
    user = session.user()
    if user is None or not user.learner():
        return
    if _homeMode == LEARN and _homeForm is not None and CN.getCurrentForm() == _homeForm:
        return
    appconfig.setMode(LEARN, session.owner(user.username()))
    home()


def signOut():
    _leave("user", True)


def deleted():
    """The account was closed: signed out, and what the device kept for the
    usage reports forgotten with it."""
    # Closing the account already made the server forget its devices.
    _leave("deleted", False)
    telemetry.forget()
    # Nobody is coming back for where that account went.
    prefs.ownedBy("")


def _leave(reason, forgetDevice):
    global _homeForm, _homeMode
    from lingo.learn import learnhome
    from lingo.live import livechannel
    from lingo.notify import notifications
    from lingo.ui import welcomeform
    learnhome.forget()
    account.flush()
    livechannel.stop()
    _homeForm = None
    _homeMode = ""

    # The server forgets this phone for the account first, while there is
    # still a session to ask with.
    def out():
        telemetry.signedOut(reason)
        session.signOut(welcomeform.show)

    if forgetDevice:
        notifications.signingOut(out)
    else:
        out()


def changeServer(url):
    """Points the app at another server, which ends the session with this one."""
    global _homeForm, _homeMode
    from lingo.live import livechannel
    from lingo.notify import notifications

    def switchOver():
        appconfig.setServerUrl(url)
        session.start(appconfig.serverUrl())
        launch()

    if appconfig.sameServer(url, session.serverUrl()) or session.user() is None:
        livechannel.stop()
        switchOver()
        return
    # Signed in: sign out the way the Sign out button does, against the
    # server still in use, before pointing anywhere else, so the old server
    # does not keep a live refresh token and this phone's push registration.
    account.flush()
    livechannel.stop()
    _homeForm = None
    _homeMode = ""

    def out():
        telemetry.signedOut("server")
        session.signOut(switchOver)

    notifications.signingOut(out)


def _unreachable():
    # There is a session, and no server to use it with.
    from lingo.ui import serverform
    f = ui.form("Lingo", "Unreachable")
    p = ui.page()
    p.add(ui.label("No connection", "LnTitle"))
    p.add(ui.text(lang.tr("The server at {0} did not answer.", session.serverUrl()), "LnText"))
    p.add(ui.primary("Try again", "retry", lambda e: launch()))
    if appconfig.serverSwitchable():
        p.add(ui.secondary("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, p)
    f.show()
