# Python twin of miscellaneous-features-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Display


def snippet():
    # tag::miscellaneous-features-java-004[]
    display = Display.getInstance()
    if display.isCallDetectionSupported() and display.isInCall():
        Log.p("Call interruption is currently active (heuristic)")
    # end::miscellaneous-features-java-004[]
