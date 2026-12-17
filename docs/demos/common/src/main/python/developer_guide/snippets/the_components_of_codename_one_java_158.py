# Python twin of the-components-of-codename-one-java-158.
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-158[]
    hi = Form("MultiButton", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    emblem = FontImage.createMaterial(FontImage.MATERIAL_STAR, "Label", 2.0)

    twoLinesNoIcon = MultiButton("MultiButton")
    twoLinesNoIcon.setTextLine2("Line 2")

    oneLineIconEmblem = MultiButton("Icon + Emblem")
    oneLineIconEmblem.setIcon(icon)
    oneLineIconEmblem.setEmblem(emblem)

    twoLinesIconEmblem = MultiButton("Icon + Emblem")
    twoLinesIconEmblem.setIcon(icon)
    twoLinesIconEmblem.setEmblem(emblem)
    twoLinesIconEmblem.setTextLine2("Line 2")

    twoLinesIconEmblemHorizontal = MultiButton("Icon + Emblem")
    twoLinesIconEmblemHorizontal.setIcon(icon)
    twoLinesIconEmblemHorizontal.setEmblem(emblem)
    twoLinesIconEmblemHorizontal.setTextLine2("Line 2 Horizontal")
    twoLinesIconEmblemHorizontal.setHorizontalLayout(True)

    twoLinesIconCheckBox = MultiButton("CheckBox")
    twoLinesIconCheckBox.setIcon(icon)
    twoLinesIconCheckBox.setCheckBox(True)
    twoLinesIconCheckBox.setTextLine2("Line 2")

    fourLinesIcon = MultiButton("With Icon")
    fourLinesIcon.setIcon(icon)
    fourLinesIcon.setTextLine2("Line 2")
    fourLinesIcon.setTextLine3("Line 3")
    fourLinesIcon.setTextLine4("Line 4")

    (hi.add(oneLineIconEmblem)
     .add(twoLinesNoIcon)
     .add(twoLinesIconEmblem)
     .add(twoLinesIconEmblemHorizontal)
     .add(twoLinesIconCheckBox)
     .add(fourLinesIcon))
    hi.show()
    # end::the-components-of-codename-one-java-158[]
