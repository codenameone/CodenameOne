# Python twin of pixelsPerMM (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::pixelsPerMM[]
    pixelsPerMM = Display.getInstance().convertToPixels(10, True) / 10.0
    # end::pixelsPerMM[]
