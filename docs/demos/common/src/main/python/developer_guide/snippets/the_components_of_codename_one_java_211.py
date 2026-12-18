# Python twin of the-components-of-codename-one-java-211.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet(createRankWidget):
    # tag::the-components-of-codename-one-java-211[]
    hi = Form("Swipe", BoxLayout(BoxLayout.Y_AXIS))
    (hi.add(createRankWidget("A Game of Thrones", "1996"))
        .add(createRankWidget("A Clash Of Kings", "1998"))
        .add(createRankWidget("A Storm Of Swords", "2000"))
        .add(createRankWidget("A Feast For Crows", "2005"))
        .add(createRankWidget("A Dance With Dragons", "2011"))
        .add(createRankWidget("The Winds of Winter", "TBD"))
        .add(createRankWidget("A Dream of Spring", "TBD")))
    hi.show()
    # end::the-components-of-codename-one-java-211[]
