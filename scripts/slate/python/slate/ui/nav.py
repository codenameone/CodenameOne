"""Decides which screen the app is on.

The app is three apps in one -- for booking, for keeping a provider's diary
and for running the business -- and which of them a user may enter is the
server's decision: it is the roles on their account, as ``/api/me`` reports
them. Each has a home screen of its own, with its own menu, and the user is in
one of them at a time. Hiding a mode here is a courtesy and not the
protection; the server refuses a provider or owner call from anyone without
the role, whatever the app shows."""
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BorderLayout

from slate import appconfig, prefs, telemetry
from slate.live import livechannel
from slate.net import account, api, session
from slate.notify import notifications
from slate.ui import lang, look, menu, ui

CLIENT = "client"
PROVIDER = "provider"
OWNER = "owner"

# The home screen last built, and the mode it is the home of.
_homeForm = None
_homeMode = ""


def isHome(form):
    """Whether ``form`` is still the home screen, for an answer that arrives
    after the user has gone to another mode or signed out and should then
    change nothing."""
    return form is not None and form is _homeForm


def launch():
    """The first screen: wherever the stored session leads."""
    from slate.ui import welcomeform

    def expired():
        livechannel.stop()
        telemetry.signedOut("expired")
        welcomeform.show()

    session.onSignedOut(expired)
    starting = ui.form("", "Starting")
    starting.getToolbar().hideToolbar()
    starting.show()
    session.restore(lambda: CN.callSerially(enter), lambda: CN.callSerially(welcomeform.show),
                    lambda: CN.callSerially(_unreachable))


def enter():
    """Someone has just signed in, or been found still signed in: their
    account's settings are fetched, applied, and then their home is shown in
    the language and the colours they chose."""
    from slate.ui import consentform
    # Where this phone is to be sent notifications, now that there is someone
    # to send them to.
    notifications.signedIn()
    # Prices are shown in the server's currency, which only the payment config
    # says.
    from java.com.codename1.appkit import Net
    api.payments().config(Net.to(lambda config: ui.setCurrency(config.currency()), lambda status, message: None))

    def loaded():
        look.apply()
        lang.apply()
        if telemetry.asked():
            home()
        else:
            # Once on a device, before the first screen that would be counted:
            # whether it may be.
            consentform.show(home)

    account.load(loaded)


def home():
    """Shows the home screen of the mode the user is in."""
    h = build()
    if h is not None:
        h.show()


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
    welcome screen showing, when nobody is signed in."""
    global _homeForm, _homeMode
    from slate.ui import welcomeform
    user = session.user()
    if user is None:
        welcomeform.show()
        return None
    livechannel.start()
    m = mode(user)
    telemetry.role(m)
    if m == OWNER:
        from slate.owner import ownerform
        h = ownerform.OwnerForm()
    elif m == PROVIDER:
        from slate.provider import providerform
        h = providerform.ProviderForm()
    else:
        from slate.client import clientform
        h = clientform.ClientForm()
    h.start()
    _homeForm = h.form()
    _homeMode = m
    return _homeForm


def mode(user):
    """The mode to open for ``user``: the one they chose last, while their
    account still allows it. With no choice made, the one their account is
    for: an owner runs the business, a provider keeps a diary, and everyone
    else books. A choice is remembered for the account that made it, so the
    next person to sign in on the same device starts where their own account
    does."""
    saved = appconfig.mode(session.owner(user.username()))
    if saved == OWNER and user.owner():
        return OWNER
    if saved == PROVIDER and user.provider():
        return PROVIDER
    if saved == CLIENT:
        return CLIENT
    return OWNER if user.owner() else PROVIDER if user.provider() else CLIENT


def switchTo(m):
    """The user chose ``m`` from the menu."""
    user = session.user()
    appconfig.setMode(m, "" if user is None else session.owner(user.username()))
    home()


def showAppointments():
    """A push notification was opened: the client's appointments, over the
    client's home, whatever mode the app was in."""
    from slate.client import appointmentsform
    user = session.user()
    if user is None:
        return
    if _homeMode != CLIENT or _homeForm is None:
        appconfig.setMode(CLIENT, session.owner(user.username()))
        h = build()
        if h is None:
            return
        appointmentsform.show(h)
        return
    appointmentsform.show(_homeForm)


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


def _stopEverything():
    global _homeForm, _homeMode
    from slate.client import reminders
    from slate.provider import devicesync
    account.flush()
    reminders.clear()
    devicesync.stop()
    livechannel.stop()
    _homeForm = None
    _homeMode = ""


def _leave(reason, forgetDevice):
    from slate.ui import welcomeform
    menu.undock()
    _stopEverything()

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
    def switchOver():
        appconfig.setServerUrl(url)
        session.start(appconfig.serverUrl())
        launch()

    if appconfig.sameServer(url, session.serverUrl()) or session.user() is None:
        livechannel.stop()
        switchOver()
        return
    # Signed in: sign out the way the Sign out button does, against the server
    # still in use, before pointing anywhere else. Session.start only forgets
    # the tokens on this phone, so the old server would keep a live refresh
    # token and this phone's push registration, and go on notifying it about
    # that account's appointments.
    _stopEverything()

    def out():
        telemetry.signedOut("server")
        session.signOut(switchOver)

    notifications.signingOut(out)


def _unreachable():
    """There is a session, and no server to use it with."""
    from slate.ui import serverform
    f = ui.form("Slate", "Unreachable")
    page = ui.page()
    page.add(ui.label("No connection", "SvTitle"))
    page.add(ui.text(lang.tr("The server at {0} did not answer.", session.serverUrl()), "SvText"))
    page.add(ui.primary("Try again", "retry", lambda e: launch()))
    if appconfig.serverSwitchable():
        page.add(ui.secondary("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, page)
    f.show()
