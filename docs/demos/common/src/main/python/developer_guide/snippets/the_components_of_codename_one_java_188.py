# Python twin of the-components-of-codename-one-java-188.
from java.com.codename1.components import ImageViewer
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel


def snippet():
    # tag::the-components-of-codename-one-java-188[]
    red = FontImage.createMaterial(FontImage.MATERIAL_LOOKS_ONE, "Label", 6.0)
    green = FontImage.createMaterial(FontImage.MATERIAL_LOOKS_TWO, "Label", 6.0)
    blue = FontImage.createMaterial(FontImage.MATERIAL_LOOKS_3, "Label", 6.0)
    gray = FontImage.createMaterial(FontImage.MATERIAL_LOOKS_4, "Label", 6.0)
    iv = ImageViewer(red)
    iv.setImageList(DefaultListModel(red, green, blue, gray))
    iv.setNavigationArrowsVisible(True)
    iv.setThumbnailsVisible(True)
    iv.setThumbnailBarHeight(6.0)  # Optional, defaults to 6mm
    hi = Form("ImageViewer", BorderLayout())
    hi.add(BorderLayout.CENTER, iv)
    hi.show()
    # end::the-components-of-codename-one-java-188[]
