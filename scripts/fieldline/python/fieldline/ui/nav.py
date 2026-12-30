"""Decides which screen the app is on.

The app is two apps in one -- the technician's day in the field and the
dispatcher's board -- and which of them a user may enter is the server's
decision: it is the roles on their account, as ``/api/me`` reports them. Each
has a home screen of its own, with its own menu. Hiding a mode here is a
courtesy and not the protection; the server refuses a dispatcher's call from
anyone without the role, whatever the app shows.

A home screen is an object with ``start()`` -- fills the screen in and starts
it talking to the server, called once before it is first shown -- and
``form()``.
"""
from java.com.codename1.ui import CN
from java.com.codename1.ui.layouts import BorderLayout

from fieldline import appconfig, prefs, telemetry
from fieldline.live import livechannel
from fieldline.net import account, session
from fieldline.notify import notifications
from fieldline.ui import lang, look, ui

FIELD = "field"
DISPATCH = "dispatch"

# The home screen last built, and the mode it is the home of.
_homeForm = None
_homeMode = ""
# Whether a sign-out is under way: the user is still known, and nothing may open
# their home and start the live channel again.
_away = False


def isHome(f):
    """Whether ``f`` is still the home screen, for an answer that arrives
    after the user has gone to another mode or signed out and should then
    change nothing."""
    return f is not None and f is _homeForm


def _tracker():
    from fieldline.field import tracker
    return tracker


def _expired():
    global _away
    from fieldline.ui import welcomeform
    _away = False
    _tracker().stop()
    livechannel.stop()
    telemetry.signedOut("expired")
    welcomeform.show()


def _welcome():
    from fieldline.ui import welcomeform
    welcomeform.show()


def launch():
    """The first screen: wherever the stored session leads."""
    global _away
    _away = False
    session.onSignedOut(_expired)
    from fieldline.field import calendarsync
    calendarsync.resume()
    starting = ui.form("", "Starting")
    starting.getToolbar().hideToolbar()
    starting.show()
    session.restore(enter, _welcome, _unreachable)


def enter():
    """Someone has just signed in, or been found still signed in: their
    account's settings are fetched, applied, and then their home is shown in
    the language and the colours they chose."""
    global _away
    _away = False
    # Where this phone is to be sent notifications, now that there is someone
    # to send them to.
    notifications.signedIn()

    def loaded():
        look.apply()
        lang.apply()
        if telemetry.asked():
            home()
        else:
            # Once on a device, before the first screen that would be
            # counted: whether it may be.
            from fieldline.ui import consentform
            consentform.show(home)

    account.load(loaded)


def home():
    """Shows the home screen of the mode the user is in."""
    f = build()
    if f is not None:
        f.show()


def refreshed():
    """The account was asked about again: back to the home screen only if the
    mode it opens in is no longer the one on screen, so somebody whose roles
    did not change is not pulled out of what they were doing."""
    user = session.user()
    if user is None or mode(user) != _homeMode:
        home()


def build():
    """Builds the home screen of the mode the user is in, without showing it:
    for a caller that is about to show something on top of it. None, and the
    welcome screen showing, when nobody is signed in, and None while somebody
    is signing out."""
    global _homeForm, _homeMode
    if _away:
        return None
    user = session.user()
    if user is None:
        _welcome()
        return None
    livechannel.start()
    m = mode(user)
    telemetry.role(m)
    if m != FIELD:
        # Off the road as far as the phone is concerned.
        _tracker().stop()
    # A dispatcher at a desk gets the console; on a phone, the board.
    if m != DISPATCH:
        from fieldline.field import todaysplit
        if todaysplit.fits():
            h = todaysplit.TodaySplit()
        else:
            from fieldline.field import todayform
            h = todayform.TodayForm()
    else:
        from fieldline.dispatch import console
        if console.fits():
            h = console.Console()
        else:
            from fieldline.dispatch import boardform
            h = boardform.BoardForm()
    # Before it starts: an answer is for the home screen only.
    _homeForm = h.form()
    _homeMode = m
    h.start()
    return _homeForm


def mode(user):
    """The mode to open for ``user``: the one they chose last while their
    account still allows it, else the one their account is for. A dispatcher
    who is not on the crew has no day of their own."""
    saved = appconfig.mode(session.owner(user.username()))
    desk = user.dispatcher() or user.admin()
    if saved == DISPATCH and desk:
        return DISPATCH
    if saved == FIELD and user.technician():
        return FIELD
    return FIELD if user.technician() else DISPATCH


def switchTo(m):
    """The user chose mode ``m`` from the menu."""
    user = session.user()
    appconfig.setMode(m, "" if user is None else session.owner(user.username()))
    home()


def showToday():
    """A notification about the plan was opened: the technician's day, unless
    it is on screen already, where the live channel has refreshed it."""
    user = session.user()
    if user is None or not user.technician():
        return
    if _homeMode == FIELD and _homeForm is not None and CN.getCurrentForm() is _homeForm:
        return
    appconfig.setMode(FIELD, session.owner(user.username()))
    home()


def signOut():
    _leave("user", True)


def deleting():
    """What to do once the server has closed the account that is signed in now:
    it is signed out, and what the device kept of it is forgotten. The answer
    can come when the session has ended, or is somebody else's."""
    owner = session.owner()
    number = session.number()

    def deleted():
        account.forget(owner)
        appconfig.forgetMode(owner)
        if session.number() == number:
            # Closing the account already made the server forget its devices.
            _leave("deleted", False)
        elif session.user() is not None:
            return
        telemetry.forget()
        # Nobody is coming back for where that account went.
        prefs.ownedBy("")

    return deleted


def _leave(reason, forgetDevice, then=None):
    global _homeForm, _homeMode, _away
    # An account that is still loading opens nothing any more.
    _away = True
    account.flush()
    _tracker().stop()
    livechannel.stop()
    _homeForm = None
    _homeMode = ""

    # The server forgets this phone for the account first, while there is
    # still a session to ask with.
    number = session.number()

    def out():
        if session.number() != number:
            # The session ended by itself, which was told and shown, and
            # somebody may have signed in since.
            if session.user() is None and then is not None:
                then()
            return

        def left():
            global _away
            _away = False
            (_welcome if then is None else then)()

        telemetry.signedOut(reason)
        session.signOut(left)

    if forgetDevice:
        notifications.signingOut(out)
    else:
        out()


def changeServer(url):
    """Points the app at another server, which ends the session with this
    one."""
    def switchOver():
        appconfig.setServerUrl(url)
        session.start(appconfig.serverUrl())
        launch()

    if appconfig.sameServer(url, session.serverUrl()) or session.user() is None:
        livechannel.stop()
        switchOver()
        return
    # Signed in: sign out the way the Sign out button does, against the server
    # still in use, before pointing anywhere else. session.start only forgets
    # the tokens on this phone, so the old server would keep a live refresh
    # token and this phone's push registration, and go on notifying it about
    # that account's jobs.
    _leave("server", True, switchOver)


def _unreachable(status, message):
    # There is a session, and no server to use it with: it did not answer, or
    # it did with the error ``status``.
    from fieldline.ui import serverform
    f = ui.form("Fieldline", "Unreachable")
    p = ui.page()
    if status == 0:
        p.add(ui.label("No connection", "WlTitle"))
    p.add(ui.text(lang.tr("The server at {0} did not answer.", session.serverUrl()) if status == 0
                  else lang.tr("Something went wrong ({0}). Try again.", str(status)), "WlText"))
    p.add(ui.primary("Try again", "retry", lambda e: launch()))
    # The way on when the session cannot be used again.
    p.add(ui.secondary("Sign in", "signInAgain", lambda e: _welcome()))
    if appconfig.serverSwitchable():
        p.add(ui.secondary("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, p)
    f.show()
