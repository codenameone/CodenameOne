# Python twin of desktop-windows-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.geom import Dimension


def snippet(w):
    # tag::desktop-windows-java-006[]
    w.setResizable(False)
    w.setDecorated(False)      # no native title bar; draw your own with a Toolbar
    w.setAlwaysOnTop(True)     # a floating palette
    w.setUtilityWindow(True)   # keep it out of the task bar where the platform allows
    w.setMinimumWindowSize(Dimension(320, 240))
    # end::desktop-windows-java-006[]
