# Python twin of battery (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.system import Battery


def snippet():
    # tag::battery[]
    if Battery.isLowPowerMode() or Battery.getLevel() < 15:
        Log.p("Skipping the background sync to save power")
    Battery.addListener(lambda level, state, lowPower: Log.p(
            "Battery " + str(level) + "%, charging "
            + str(state == Battery.STATE_CHARGING)))
    # end::battery[]
