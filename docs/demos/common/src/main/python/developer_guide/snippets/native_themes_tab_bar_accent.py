# Python twin of native-themes-tab-bar-accent (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Hashtable


def snippet():
    # tag::native-themes-tab-bar-accent[]
    accent = Hashtable()
    accent.put("@accent-color", "ff2d95")
    accent.put("@accent-color-dark", "ff5fb0")
    # The iOS light mode drop over the selected tab: decimal 0xff2d95
    accent.put("@tabSelLensTintColorInt", "16723349")
    UIManager.getInstance().addThemeProps(accent)
    # Components already on screen keep the styles they resolved, so refresh them
    current = Display.getInstance().getCurrent()
    if current is not None:
        current.refreshTheme()
        current.revalidate()
    # end::native-themes-tab-bar-accent[]
