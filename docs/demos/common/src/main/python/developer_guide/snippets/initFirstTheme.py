# Python twin of initFirstTheme (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::initFirstTheme[]
    theme = UIManager.initFirstTheme("/theme")
    # end::initFirstTheme[]
