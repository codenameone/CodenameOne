# Python twin of system-bars (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import SystemBars


def snippet():
    # tag::system-bars[]
    SystemBars.setStatusBarStyle(SystemBars.STYLE_LIGHT_CONTENT)
    SystemBars.setStatusBarColor(0xff1a237e)
    SystemBars.setNavigationBarColor(0xff1a237e, True)
    # end::system-bars[]
