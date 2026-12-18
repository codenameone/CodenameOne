# Python twin of the-components-of-codename-one-java-190.
from java.com.codename1.components import ScaleImageButton, ScaleImageLabel
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codename1.ui.table import TableLayout


def snippet():
    # tag::the-components-of-codename-one-java-190[]
    tl = TableLayout(2, 2)
    hi = Form("ScaleImageButton/Label", tl)
    s = UIManager.getInstance().getComponentStyle("Button")
    icon = FontImage.createMaterial(FontImage.MATERIAL_WARNING, s)
    fillLabel = ScaleImageLabel(icon)
    fillLabel.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL)
    fillButton = ScaleImageButton(icon)
    fillButton.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL)
    (hi.add(tl.createConstraint().widthPercentage(20), ScaleImageButton(icon))
        .add(tl.createConstraint().widthPercentage(80), ScaleImageLabel(icon))
        .add(fillLabel)
        .add(fillButton))
    hi.show()
    # end::the-components-of-codename-one-java-190[]
