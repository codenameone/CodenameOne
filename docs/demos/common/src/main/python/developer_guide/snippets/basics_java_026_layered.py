# Python twin of basics-java-026-layered. The form is built by the guide's
# createForm() helper; only the layering call is the region.
from java.com.codename1.ui import Button, Display, Font, FontImage, Form
from java.com.codename1.ui.layouts import FlowLayout, LayeredLayout


def snippet():
    hi = Form("Layered Layout")
    w = min(Display.getInstance().getDisplayWidth(), Display.getInstance().getDisplayHeight())
    settingsLabel = Button("")
    settingsStyle = settingsLabel.getAllStyles()
    settingsStyle.setFgColor(0xff)
    settingsStyle.setBorder(None)
    settingsStyle.setBgColor(0xff00)
    settingsStyle.setBgTransparency(255)
    settingsStyle.setFont(settingsLabel.getUnselectedStyle().getFont().derive(w // 3, Font.STYLE_PLAIN))
    FontImage.setMaterialIcon(settingsLabel, FontImage.MATERIAL_SETTINGS)
    close = Button("")
    close.setUIID("Container")
    close.getAllStyles().setFgColor(0xff0000)
    FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE)
    # tag::basics-java-026-layered[]
    hi.add(LayeredLayout.encloseIn(settingsLabel,
                                   FlowLayout.encloseRight(close)))
    # end::basics-java-026-layered[]
    return hi
