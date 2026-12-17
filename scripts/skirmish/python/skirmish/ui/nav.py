"""Where the game goes: the first screen, home, a challenge link, a shared
pack, the admin console, and the screen a notification names."""
from java.com.codename1.ui import CN

from skirmish import appconfig
from skirmish.net import session

_pending = {"challenge": None, "pack": None}


def launch():
    from skirmish.ui import signinform, ui
    _pending["challenge"] = appconfig.challengeCode()
    _pending["pack"] = appconfig.packId()
    session.onSignedOut(lambda: CN.callSerially(signinform.show))

    def unreachable():
        signinform.show()
        ui.toast("The server did not answer. Is it running?")

    session.restore(lambda: CN.callSerially(enter),
                    lambda: CN.callSerially(signinform.show),
                    lambda: CN.callSerially(unreachable))


def enter():
    """The first screen once someone is signed in: a link the game was opened
    with, the admin console when that was the mode chosen last, or home."""
    from skirmish.engage import notifications, store
    from skirmish.forge import packscreen
    notifications.signedIn()
    store.resend()
    code = _pending["challenge"]
    if code is not None:
        _pending["challenge"] = None
        challenge(code)
        return
    pack = _pending["pack"]
    if pack is not None:
        _pending["pack"] = None
        packscreen.show(pack)
        return
    user = session.user()
    if user is not None and user.admin() and appconfig.mode(user.username()) == "admin":
        adminConsole()
        return
    home()


def signedIn():
    """Signed in just now, from the sign-in or registration screen."""
    from skirmish.engage import friends, telemetry
    telemetry.signedIn()
    friends.claimPending()
    enter()


def home():
    from skirmish.ui import homeform
    user = session.user()
    appconfig.setMode("player", "" if user is None else user.username())
    homeform.show()


def challenge(code):
    from skirmish.ui import matchmakingform
    matchmakingform.join(code)


def adminConsole():
    from skirmish.admin import adminconsole
    appconfig.setMode("admin", session.user().username())
    adminconsole.show()


def screen(name):
    """The screen a push notification or a deep link names."""
    from skirmish.forge import forgehome
    from skirmish.ui import deckform, friendsform, matchmakingform
    if name == "shop":
        shop()
    elif name == "friends":
        friendsform.show()
    elif name == "forge":
        forgehome.show()
    elif name == "deck":
        deckform.show()
    elif name == "battle":
        matchmakingform.queue()
    else:
        home()


def shop():
    from skirmish.ui import shopform
    shopform.show()


def signOut():
    from skirmish.engage import notifications
    from skirmish.ui import signinform
    notifications.signingOut(lambda: session.signOut(lambda: CN.callSerially(signinform.show)))
