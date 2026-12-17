"""Where the app goes: launch, the home screen for a person's mode, sign out,
and the server switch."""
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BorderLayout

from parley import appconfig, prefs, telemetry
from parley.chat import media, messenger
from parley.net import account, session
from parley.notify import notifications
from parley.ui import lang, look, ui

CHATS = "chats"
ADMIN = "admin"


class _State:
    homeForm = None
    homeMode = ""


_s = _State()


def isHome(form):
    return form is not None and _s.homeForm is not None and form.equals(_s.homeForm)


def launch():
    """Starts the app: restores the session, or shows the welcome screen."""
    from parley.ui import welcomeform

    def expired():
        messenger.stop()
        telemetry.signedOut("expired")
        welcomeform.show()

    session.onSignedOut(expired)
    starting = ui.form("", "Starting")
    starting.getToolbar().hideToolbar()
    starting.show()
    session.restore(enter, welcomeform.show, unreachable)


def enter():
    """Someone is signed in: their account, their language, their keys, then home."""
    from parley.ui import consentform
    # Where this phone is to be sent notifications, now that there is someone
    # to send them to.
    notifications.signedIn()

    def loaded():
        look.apply()
        lang.apply()
        media.cleanUp()

        def ready():
            if telemetry.asked():
                home()
            else:
                # Once on a device, before the first screen that would be
                # counted: whether it may be.
                consentform.show(home)

        def failed(status, message):
            ui.say(message)
            unreachable()

        messenger.start(ready, failed)

    account.load(loaded)


def home():
    h = build()
    if h is not None:
        h.show()


def refreshed():
    user = session.user()
    if user is None or mode(user) != _s.homeMode:
        home()


def build():
    """Builds the home screen for the person's mode; None when nobody is signed in."""
    from parley.admin import adminform
    from parley.ui import chatsform, welcomeform
    user = session.user()
    if user is None:
        welcomeform.show()
        return None
    m = mode(user)
    telemetry.role(m)
    h = adminform.AdminForm() if m == ADMIN else chatsform.ChatsForm()
    h.start()
    _s.homeForm = h.form()
    _s.homeMode = m
    return _s.homeForm


def mode(user):
    saved = appconfig.mode(session.owner(user.username()))
    if saved == ADMIN and user.admin():
        return ADMIN
    return CHATS


def switchTo(m):
    user = session.user()
    appconfig.setMode(m, "" if user is None else session.owner(user.username()))
    home()


def showConversation(conversationId):
    """Opens a conversation from anywhere: a push, a link."""
    from parley.ui import chatform
    user = session.user()
    if user is None or not conversationId:
        return
    current = CN.getCurrentForm()
    if chatform.conversationOf(current) == conversationId:
        return
    if _s.homeMode != CHATS or _s.homeForm is None:
        appconfig.setMode(CHATS, session.owner(user.username()))
        build()
    chatform.show(conversationId, _s.homeForm)


def signOut():
    _leave("user", True)


def deleted():
    """The account was closed: erase what this device holds for it."""
    owner = session.owner()
    # Closing the account already made the server forget its devices.
    _leave("deleted", False)
    messenger.wipe(owner)
    telemetry.forget()
    # Nobody is coming back for where that account went.
    prefs.ownedBy("")


def _leave(reason, forgetDevice):
    from parley.ui import welcomeform
    account.flush()
    messenger.stop()
    _s.homeForm = None
    _s.homeMode = ""

    # The server forgets this phone for the account first, while there is
    # still a session to ask with. The device's keys and history stay in its
    # vault, so signing back in on this phone finds them again; the
    # delete-account path wipes them.
    def out():
        telemetry.signedOut(reason)
        session.signOut(welcomeform.show)

    if forgetDevice:
        notifications.signingOut(out)
    else:
        out()


def changeServer(url):
    def switchOver():
        appconfig.setServerUrl(url)
        session.start(appconfig.serverUrl())
        launch()

    if appconfig.sameServer(url, session.serverUrl()) or session.user() is None:
        messenger.stop()
        switchOver()
        return
    # Signed in: sign out the way the Sign out button does, against the server
    # still in use, before pointing anywhere else.
    account.flush()
    messenger.stop()
    _s.homeForm = None
    _s.homeMode = ""

    def gone():
        telemetry.signedOut("server")
        session.signOut(switchOver)

    notifications.signingOut(gone)


def unreachable():
    from parley.ui import serverform
    form = ui.form("Parley", "Unreachable")
    page = ui.page()
    page.add(ui.label("No connection", "PlTitle"))
    page.add(ui.text(lang.tr("The server at {0} did not answer.", session.serverUrl()), "PlText"))
    page.add(ui.primary("Try again", "retry", lambda e: launch()))
    if appconfig.serverSwitchable():
        page.add(ui.secondary("Server address", "server", lambda e: serverform.show(form)))
    form.add(BorderLayout.CENTER, page)
    form.show()
