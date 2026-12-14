"""Bastion: a bank and an exchange that keep a customer's money behind a
lock, written in Python on Codename One.

Where things are:

- ``bastion.security`` -- the keys, the lock, the device's signing key,
  what keeps the screen and the clipboard quiet, and the Security Center's
  read of all of it.
- ``bastion.net`` -- the guard every request passes, the session, and the
  REST clients generated from ``shared``.
- ``bastion.money`` -- assets and the way amounts are written and read.
- ``bastion.ui`` -- every screen, for customers and for staff.

The server and the contract it shares with this app (``shared``) are Java,
the same modules as the Java edition of this template.
"""
from bastion import appconfig
from bastion.money import amounts
from bastion.net import guard, session
from bastion.security import devicekey, keys, lock, protect
from bastion.ui import lang, lockform, nav, signinform, ui


class _Screens(lock.Screens):
    def showLocked(self):
        lockform.show(lambda: session.signOut(signedOut if keys.protectedByUser() else signInAgain))

    def showUnlocked(self, previous):
        def restored():
            devicekey.revokeOrphan()
            if previous is not None:
                ui.reshow(previous)
            else:
                home()

        session.restore(restored, signInScreen, signInScreen)


def main():
    lang.apply()
    amounts.useLocale()
    if not guard.install():
        fatal = ui.form("Bastion")
        fatal.add(ui.title("Bastion cannot start"))
        fatal.add(ui.text(lang.tr("The network protection could not be installed, so "
                                  "Bastion will not connect. Reinstall the app.")))
        ui.show(fatal, False)
        return
    protect.install()
    session.start(appconfig.serverUrl())

    def whenSignedOut():
        if not lock.isLocked():
            signInScreen()

    session.onSignedOut(whenSignedOut)
    nav.install(signedOut)
    lock.install(_Screens())
    if session.hasStoredSession() and keys.exists() and keys.protectedByUser():
        lock.lockAtStart()
    elif session.hasStoredSession() and keys.openPlain():
        session.restore(lock.lock, signInScreen, signInScreen)
    else:
        signInScreen()


def start():
    """The app came to the front (the entry class calls this)."""
    lock.resumed()
    protect.resumed()


def stop():
    """The app went to the back (the entry class calls this)."""
    lock.paused()


def signedOut():
    """Signed out on purpose: every key on this device goes with it."""
    def wiped(done):
        lock.reset()
        signInScreen()

    keys.wipe().ready(wiped)


def signInAgain():
    lock.reset()
    signInScreen()


def signInScreen():
    keys.signedIn()

    def signedIn():
        lock.reset()
        if keys.claim(session.username()):
            session.resealTokens()
        devicekey.revokeOrphan()
        home()

    signinform.show(signedIn)


def home():
    nav.home()


main()
