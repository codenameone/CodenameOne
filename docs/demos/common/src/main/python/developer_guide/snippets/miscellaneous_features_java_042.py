# Python twin of miscellaneous-features-java-042 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Math
from java.com.codename1.ui import Display


def snippet(baseRowHeight, baseIconSize, drawingArea, g):
    # tag::miscellaneous-features-java-042[]
    display = Display.getInstance()
    # 1.0 when the user has not asked for larger text, so the same
    # arithmetic works either way
    scale = display.getLargerTextScale() if display.isLargerTextEnabled() else 1.0

    # a custom-painted row has no Style for the theme to scale, so give it
    # the same preference the theme fonts get
    rowHeight = Math.round(baseRowHeight * scale)
    iconSize = Math.round(baseIconSize * scale)
    drawingArea.setPreferredH(rowHeight)
    g.drawRect(0, 0, iconSize, iconSize)
    # end::miscellaneous-features-java-042[]
