"""The app lock. Bastion locks on start, after IDLE_LOCK_MILLIS without a
touch and after BACKGROUND_LOCK_MILLIS in the background. Locking forgets
the keys and the tokens in memory, and covers the screen; unlocking opens
the keys again (biometric, PIN or the password) and puts the screen that
was there back.
"""
from java.com.codename1.security import Biometrics
from java.com.codename1.ui import CN, Dialog
from java.com.codename1.ui.animations import CommonTransitions
from java.java.lang import System

from bastion import appconfig

_IDLE_CHECK_MILLIS = 5000


class Screens:
    """What the app shows when it locks and unlocks."""

    def showLocked(self):
        pass

    def showUnlocked(self, previous):
        pass


class _State:
    screens = None
    locked = False
    lastTouch = 0
    backgroundSince = 0
    hidden = None
    ticking = False
    lastForm = None


_s = _State()


def _now():
    return System.currentTimeMillis()


def install(app):
    _s.screens = app
    _s.lastTouch = _now()


def watch(form):
    """Counts touches on ``form`` as activity."""
    _listen(form)
    _s.lastForm = form
    if not _s.ticking:
        _s.ticking = True
        CN.setTimeout(_IDLE_CHECK_MILLIS, _tick)


def _listen(form):
    if form.getClientProperty("bastion.lock.watched") is not None:
        return
    form.putClientProperty("bastion.lock.watched", True)
    form.addPointerPressedListener(lambda evt: touched())
    form.addPointerDraggedListener(lambda evt: touched())


def _tick():
    try:
        current = CN.getCurrentForm()
        if isinstance(current, Dialog):
            _listen(current)
        _checkIdle()
    finally:
        CN.setTimeout(_IDLE_CHECK_MILLIS, _tick)


def touched():
    _s.lastTouch = _now()


def isLocked():
    return _s.locked


def biometricsAvailable():
    bio = Biometrics.getInstance()
    return bio.isSupported() and bio.canAuthenticate()


def lock():
    from bastion.net import session
    from bastion.security import devicekey, keys
    if _s.locked or not session.hasTokens() or _s.screens is None:
        return
    _s.locked = True
    devicekey.dropFromMemory()
    keys.lockKey()
    session.suspend()
    current = CN.getCurrentForm()
    if isinstance(current, Dialog):
        # A dialog is a question asked of whoever was there; it does not
        # survive the lock.
        current.setTransitionOutAnimator(CommonTransitions.createEmpty())
        current.dispose()
        current = _s.lastForm
    _s.hidden = current
    _s.screens.showLocked()


def defer(form):
    """A screen asked for while locked: shown when the lock opens."""
    _s.hidden = form


def lockAtStart():
    if _s.screens is None:
        return
    _s.locked = True
    _s.hidden = None
    _s.screens.showLocked()


def paused():
    from bastion.security import protect
    _s.backgroundSince = _now()
    protect.paused()


def resumed():
    if _s.backgroundSince > 0 and _now() - _s.backgroundSince >= appconfig.BACKGROUND_LOCK_MILLIS:
        lock()
    _s.backgroundSince = 0
    touched()


def _checkIdle():
    if not _s.locked and _now() - _s.lastTouch >= appconfig.IDLE_LOCK_MILLIS:
        lock()


def unlockWithBiometric(failed):
    from bastion.security import keys
    from bastion.ui import lang
    keys.unlockWithBiometric(lang.tr("Unlock Bastion and the keys that sign your payments"),
                             _unlocked, failed)


def unlockWithPin(pin, result):
    from bastion.security import keys

    class Opened(keys.PinResult):
        def unlocked(self):
            result.unlocked()
            _unlocked()

        def wrong(self, left):
            result.wrong(left)

        def wiped(self):
            result.wiped()

        def failed(self, why):
            result.failed(why)

    keys.unlockWithPin(pin, Opened())


def reset():
    _s.locked = False
    _s.hidden = None
    touched()


def _unlocked():
    _s.locked = False
    touched()
    previous = _s.hidden
    _s.hidden = None
    if _s.screens is not None:
        _s.screens.showUnlocked(previous)


def unlocked():
    _unlocked()
