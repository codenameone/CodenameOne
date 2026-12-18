"""Keeping the screen to oneself: a cover over the app in the task switcher,
and a lock that asks for the device's biometrics when the app comes back."""
import time

from java.com.codename1.security import Biometrics, DeviceIntegrity
from java.com.codename1.ui import CN, Container, FontImage, Form, Label, Painter
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager

from parley import prefs
from parley.net import session

_GRACE_MILLIS = 60000


class _State:
    pausedAt = 0
    locked = False


_s = _State()


def _now():
    return int(time.time() * 1000)


class _Cover(Painter):
    def paint(self, g, rect):
        g.setColor(UIManager.getInstance().getComponentStyle("PlLock").getBgColor())
        g.setAlpha(255)
        g.fillRect(rect.getX(), rect.getY(), rect.getWidth(), rect.getHeight())


def shown():
    """A screen was shown: apply the secure-screen setting to it."""
    DeviceIntegrity.setSecureScreen(prefs.screenSecurity())


def paused():
    """The app went to the background: cover what the task switcher would show."""
    _s.pausedAt = _now()
    if prefs.screenSecurity() or prefs.appLock():
        current = CN.getCurrentForm()
        if current is not None:
            current.setGlassPane(_Cover())
            current.repaint()


def resumed():
    current = CN.getCurrentForm()
    away = _s.pausedAt == 0 or _now() - _s.pausedAt > _GRACE_MILLIS
    if (prefs.appLock() and session.user() is not None and away and not _s.locked
            and Biometrics.getInstance().canAuthenticate()):
        _lock(current)
        return
    if current is not None and isinstance(current.getGlassPane(), _Cover):
        current.setGlassPane(None)
        current.repaint()
    shown()


def _lock(behind):
    _s.locked = True
    form = Form("", BorderLayout())
    form.setUIID("PlLock")
    form.getToolbar().hideToolbar()
    form.setName("Locked")
    form.getContentPane().setSafeArea(True)
    icon = Label("", "PlLockTitle")
    FontImage.setMaterialIcon(icon, FontImage.MATERIAL_LOCK, 14)
    from parley.ui import ui
    middle = BoxLayout.encloseY(icon, Label("Parley is locked", "PlLockTitle"),
                                ui.secondary("Unlock", "unlock", lambda e: _ask(form, behind)))
    form.add(BorderLayout.CENTER, BorderLayout.centerAbsolute(middle))
    form.show()
    _ask(form, behind)


def _ask(lock, behind):
    def unlocked(ok):
        if ok is True:
            from parley.ui import nav
            _s.locked = False
            if behind is not None:
                if isinstance(behind.getGlassPane(), _Cover):
                    behind.setGlassPane(None)
                behind.showBack()
            else:
                nav.home()
            shown()

    # Stays on the lock screen when refused; the button asks again.
    Biometrics.getInstance().authenticate("Unlock Parley").ready(unlocked).except_(lambda failed: None)
