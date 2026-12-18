"""Light, dark or the device's own, and the desktop's colours."""
from java.com.codename1.ui import CN
from java.com.codename1.ui.plaf import UIManager

from parley import prefs


def apply():
    theme = prefs.theme()
    if theme == prefs.THEME_DARK:
        CN.setDarkMode(True)
    elif theme == prefs.THEME_LIGHT:
        CN.setDarkMode(False)
    else:
        CN.setDarkMode(None)
    if CN.isDesktop():
        # On a desktop the platform's theme takes the colours and the font the
        # user chose for the whole machine -- the accent among them. It reaches
        # only what that theme styles, which is what the admin console wears.
        UIManager.getInstance().setUseNativeColors(True)
        UIManager.getInstance().setUseNativeFonts(True)
    UIManager.getInstance().refreshTheme()


def dark():
    return CN.isDarkMode() is True
