# Python twin of the-components-of-codename-one-java-187.
from java.com.codename1.components import ImageViewer
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-187[]
    duke = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    hi = Form("ImageViewer", BorderLayout())
    iv = ImageViewer(duke)
    hi.add(BorderLayout.CENTER, iv)
    hi.show()
    # end::the-components-of-codename-one-java-187[]
