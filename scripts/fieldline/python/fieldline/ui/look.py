"""Light or dark.

``theme.css`` has both: every rule has its dark twin in the block at the end
of the file. Which of the two a component gets is decided when its style is
resolved, so a screen built after apply() is in the new look and one already
built is not -- the caller rebuilds what is on screen.
"""
from java.com.codename1.ui import CN
from java.com.codename1.ui.plaf import UIManager

from fieldline import prefs


def apply():
    """Makes the look the one chosen in Settings: light, dark, or whichever
    the device is in."""
    theme = prefs.theme()
    if theme == prefs.THEME_DARK:
        CN.setDarkMode(True)
    elif theme == prefs.THEME_LIGHT:
        CN.setDarkMode(False)
    else:
        CN.setDarkMode(None)
    if CN.isDesktop():
        # On a desktop the platform's theme takes the colours and the font the
        # user chose for the whole machine -- the accent among them. It
        # reaches only what that theme styles, which is what the admin console
        # wears; see layouts.
        UIManager.getInstance().setUseNativeColors(True)
        UIManager.getInstance().setUseNativeFonts(True)
    UIManager.getInstance().refreshTheme()


def dark():
    """Whether the app is drawn dark right now. A platform that cannot say is
    taken to be light."""
    d = CN.isDarkMode()
    return d is not None and bool(d)
