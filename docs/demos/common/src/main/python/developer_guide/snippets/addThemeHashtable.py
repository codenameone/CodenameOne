# Python twin of addThemeHashtable (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Hashtable


def snippet(largeFont):
    # tag::addThemeHashtable[]
    h = Hashtable()
    h.put("font", largeFont)
    UIManager.getInstance().addThemeProps(h)
    Display.getInstance().getCurrent().refreshTheme()
    # end::addThemeHashtable[]
