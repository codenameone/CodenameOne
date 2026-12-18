# Python twin of haptic-pattern (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Haptics


def snippet():
    # tag::haptic-pattern[]
    # Wait 0 ms, buzz 40 ms, pause 80 ms, buzz 120 ms.
    Haptics.pattern([0, 40, 80, 120])
    # end::haptic-pattern[]
