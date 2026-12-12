# Python twin of initNamedTheme (scripts/developer-guide/python_twins.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::initNamedTheme[]
    theme = UIManager.initNamedTheme("/theme", "Theme")
    # end::initNamedTheme[]
