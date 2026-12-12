# Python twin of the-components-of-codename-one-java-025.
from java.com.codename1.ui import Form, TextComponent
from java.com.codename1.ui.layouts import TextModeLayout
from java.com.codename1.ui.table import TableLayout  # the type of tl.createConstraint()


def snippet():
    # tag::the-components-of-codename-one-java-025[]
    tl = TextModeLayout(3, 2)
    f = Form("Pixel Perfect", tl)
    title = TextComponent().label("Title")
    price = TextComponent().label("Price")
    location = TextComponent().label("Location")
    description = TextComponent().label("Description").multiline(True)

    f.add(tl.createConstraint().horizontalSpan(2), title)
    f.add(tl.createConstraint().widthPercentage(30), price)
    f.add(tl.createConstraint().widthPercentage(70), location)
    f.add(tl.createConstraint().horizontalSpan(2), description)
    f.setEditOnShow(title.getField())
    f.show()
    # end::the-components-of-codename-one-java-025[]
