# Python twin of native-themes-tab-bar-accent (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Hashtable


def snippet():
    # tag::native-themes-tab-bar-accent[]
    accent = Hashtable()
    accent.put("@accent-color", "ff2d95")
    accent.put("@accent-color-dark", "ff5fb0")
    UIManager.getInstance().addThemeProps(accent)
    # end::native-themes-tab-bar-accent[]
