# Python twin of the-components-of-codename-one-java-156.
from java.com.codename1.ui import ButtonGroup, CheckBox, FontImage, Form, RadioButton
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-156[]
    hi = Form("RadioButton", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    cb1 = CheckBox.createToggle("CheckBox No Icon")
    cb1.setSelected(True)
    cb2 = CheckBox.createToggle("CheckBox With Icon", icon)
    cb3 = CheckBox.createToggle("CheckBox Opposite True", icon)
    cb4 = CheckBox.createToggle("CheckBox Opposite False", icon)
    cb3.setOppositeSide(True)
    cb4.setOppositeSide(False)
    bg = ButtonGroup()
    rb1 = RadioButton.createToggle("Radio 1", bg)
    rb2 = RadioButton.createToggle("Radio 2", bg)
    rb3 = RadioButton.createToggle("Radio 3", icon, bg)
    rb2.setSelected(True)
    hi.add(cb1).add(cb2).add(cb3).add(cb4).add(rb1).add(rb2).add(rb3)
    hi.show()
    # end::the-components-of-codename-one-java-156[]
