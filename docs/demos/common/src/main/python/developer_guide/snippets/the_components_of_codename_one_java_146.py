# Python twin of the-components-of-codename-one-java-146.
from java.com.codename1.ui import Component, FontImage, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-146[]
    hi = Form("Label Position", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    left = Label("Left", icon)
    left.setTextPosition(Component.LEFT)
    right = Label("Right", icon)
    right.setTextPosition(Component.RIGHT)
    bottom = Label("Bottom", icon)
    bottom.setTextPosition(Component.BOTTOM)
    top = Label("Top", icon)
    top.setTextPosition(Component.TOP)
    hi.add(left).add(right).add(bottom).add(top)
    hi.show()
    # end::the-components-of-codename-one-java-146[]
