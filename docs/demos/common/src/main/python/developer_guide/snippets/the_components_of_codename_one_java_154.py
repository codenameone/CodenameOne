# Python twin of the-components-of-codename-one-java-154.
from java.com.codename1.ui import Form, PickerComponent, TextComponent
from java.com.codename1.ui.layouts import TextModeLayout
from java.com.codename1.ui.validation import LengthConstraint, NumericConstraint, Validator
from java.java.util import Date


def snippet():
    # tag::the-components-of-codename-one-java-154[]
    tl = TextModeLayout(3, 2)
    f = Form("Pixel Perfect", tl)
    title = TextComponent().label("Title")
    price = TextComponent().label("Price")
    location = TextComponent().label("Location")
    date = PickerComponent.createDate(Date()).label("Date")
    description = TextComponent().label("Description").multiline(True)
    val = Validator()
    val.addConstraint(title, LengthConstraint(2))
    val.addConstraint(price, NumericConstraint(True))
    f.add(tl.createConstraint().widthPercentage(60), title)
    f.add(tl.createConstraint().widthPercentage(40), date)
    f.add(location)
    f.add(price)
    f.add(tl.createConstraint().horizontalSpan(2), description)
    f.setEditOnShow(title.getField())
    f.show()
    # end::the-components-of-codename-one-java-154[]
