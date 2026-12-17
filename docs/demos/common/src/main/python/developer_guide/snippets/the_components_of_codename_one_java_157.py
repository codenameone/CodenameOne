# Python twin of the-components-of-codename-one-java-157.
from java.com.codename1.ui import ButtonGroup, CheckBox, ComponentGroup, Form, RadioButton
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-157[]
    hi = Form("ComponentGroup", BoxLayout(BoxLayout.Y_AXIS))
    cb1 = CheckBox.createToggle("CheckBox 1")
    cb2 = CheckBox.createToggle("CheckBox 2")
    cb3 = CheckBox.createToggle("CheckBox 3")
    cb4 = CheckBox.createToggle("CheckBox 4")
    bg = ButtonGroup()
    rb1 = RadioButton.createToggle("Radio 1", bg)
    rb2 = RadioButton.createToggle("Radio 2", bg)
    rb3 = RadioButton.createToggle("Radio 3", bg)
    (hi.add(ComponentGroup.enclose(cb1, cb2, cb3, cb4))
     .add(ComponentGroup.encloseHorizontal(rb1, rb2, rb3)))
    hi.show()
    # end::the-components-of-codename-one-java-157[]
