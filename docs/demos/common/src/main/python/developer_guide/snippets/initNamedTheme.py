# Python twin of initNamedTheme (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::initNamedTheme[]
    theme = UIManager.initNamedTheme("/theme", "Theme")
    # end::initNamedTheme[]
