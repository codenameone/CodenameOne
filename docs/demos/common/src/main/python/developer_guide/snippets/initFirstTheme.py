# Python twin of initFirstTheme (scripts/developer-guide/python_twins.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::initFirstTheme[]
    theme = UIManager.initFirstTheme("/theme")
    # end::initFirstTheme[]
