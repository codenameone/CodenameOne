"""Where the game goes: the first screen, home, a challenge link, a shared
pack, the admin console, and the screen a notification names."""
from java.com.codename1.ui import CN

from dash import appconfig
from dash.net import session

_pending = {"challenge": None, "pack": None}


def launch():
    from dash.ui import signinform, ui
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
    from dash.engage import notifications, store
    from dash.forge import packscreen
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
    from dash.engage import friends, telemetry
    telemetry.signedIn()
    friends.claimPending()
    enter()


def home():
    from dash.ui import homeform
    user = session.user()
    appconfig.setMode("player", "" if user is None else user.username())
    homeform.show()


def challenge(code):
    from dash.ui import racelobby
    racelobby.join(code)


def adminConsole():
    from dash.admin import adminconsole
    appconfig.setMode("admin", session.user().username())
    adminconsole.show()


def screen(name):
    """The screen a push notification or a deep link names."""
    from dash.forge import forgehome
    from dash.ui import crewsform, friendsform, racelobby, runform, runnerform, scoresform
    if name == "shop":
        shop()
    elif name == "friends":
        friendsform.show()
    elif name == "forge":
        forgehome.show()
    elif name == "runner":
        runnerform.show()
    elif name == "race":
        racelobby.quick(None)
    elif name == "daily":
        runform.daily()
    elif name == "crews":
        crewsform.show()
    elif name is not None and name.startswith("level:"):
        scoresform.show(name[6:], None)
    else:
        home()


def shop():
    from dash.ui import shopform
    shopform.show()


def signOut():
    from dash.engage import notifications
    from dash.ui import signinform
    notifications.signingOut(lambda: session.signOut(lambda: CN.callSerially(signinform.show)))
