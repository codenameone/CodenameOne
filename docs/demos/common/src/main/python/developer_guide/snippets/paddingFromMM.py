# Python twin of paddingFromMM (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import Style


def snippet(myButton, pixelsPerMM):
    # tag::paddingFromMM[]
    myButton.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_PIXELS)
    pixels = int(1.5 * pixelsPerMM)
    myButton.getAllStyles().setPadding(pixels, pixels, pixels, pixels)
    # end::paddingFromMM[]
