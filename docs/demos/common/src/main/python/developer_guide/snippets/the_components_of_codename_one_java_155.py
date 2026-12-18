# Python twin of the-components-of-codename-one-java-155.
from java.com.codename1.ui import ButtonGroup, CheckBox, FontImage, Form, RadioButton
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-155[]
    hi = Form("CheckBox", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    cb1 = CheckBox("CheckBox No Icon")
    cb1.setSelected(True)
    cb2 = CheckBox("CheckBox With Icon", icon)
    cb3 = CheckBox("CheckBox Opposite True", icon)
    cb4 = CheckBox("CheckBox Opposite False", icon)
    cb3.setOppositeSide(True)
    cb4.setOppositeSide(False)
    rb1 = RadioButton("Radio 1")
    rb2 = RadioButton("Radio 2")
    rb3 = RadioButton("Radio 3", icon)
    ButtonGroup(rb1, rb2, rb3)
    rb2.setSelected(True)
    hi.add(cb1).add(cb2).add(cb3).add(cb4).add(rb1).add(rb2).add(rb3)
    hi.show()
    # end::the-components-of-codename-one-java-155[]
