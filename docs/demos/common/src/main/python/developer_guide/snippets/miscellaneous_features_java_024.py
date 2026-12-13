# Python twin of miscellaneous-features-java-024 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ImageViewer
from java.com.codename1.capture import Capture
from java.com.codename1.io import Log
from java.com.codename1.ui import Form, FontImage, Image, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::miscellaneous-features-java-024[]
    hi = Form("Capture", BorderLayout())
    hi.setToolbar(Toolbar())
    s = UIManager.getInstance().getComponentStyle("Title")
    icon = FontImage.createMaterial(FontImage.MATERIAL_CAMERA, s)

    iv = ImageViewer(icon)

    def onCapture(ev):
        filePath = Capture.capturePhoto()
        if filePath is not None:
            try:
                m = iv.getImageList()
                img = Image.createImage(filePath)
                if m is None:
                    m = DefaultListModel(img)
                    iv.setImageList(m)
                    iv.setImage(img)
                else:
                    m.addItem(img)
                m.setSelectedIndex(m.getSize() - 1)
            except OSError as err:
                Log.e(err)

    hi.getToolbar().addCommandToRightBar("", icon, onCapture)

    hi.add(BorderLayout.CENTER, iv)
    hi.show()
    # end::miscellaneous-features-java-024[]
