# Python twin of the-components-of-codename-one-java-175.
from java.com.codename1.ui import Component, FontImage, Label


def snippet():
    focus = Label("")
    # tag::the-components-of-codename-one-java-175[]
    focus.getAllStyles().setBgTransparency(100)
    focus.setIcon(FontImage.createMaterial(FontImage.MATERIAL_STAR, "Label", 3.0))
    focus.setAlignment(Component.RIGHT)
    # end::the-components-of-codename-one-java-175[]
