# Python twin of brightness (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.system import ScreenBrightness


def snippet():
    # tag::brightness[]
    # A boarding pass screen: full brightness, and the screen stays on
    ScreenBrightness.set(1.0)
    ScreenBrightness.setKeepScreenOn(True)

    # Later, when the user leaves the screen
    ScreenBrightness.reset()
    ScreenBrightness.setKeepScreenOn(False)
    # end::brightness[]
