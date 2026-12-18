# Python twin of the-components-of-codename-one-java-211-helper.
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import SwipeableContainer
from java.com.codename1.ui.layouts import FlowLayout


def snippet(createStarRankSlider):
    # tag::the-components-of-codename-one-java-211-helper[]
    def createRankWidget(title, year):
        button = MultiButton(title)
        button.setTextLine2(year)
        return SwipeableContainer(FlowLayout.encloseCenterMiddle(createStarRankSlider()),
            button)
    # end::the-components-of-codename-one-java-211-helper[]
