# Python twin of miscellaneous-features-java-028 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ImageViewer
from java.com.codename1.io import Log
from java.com.codename1.ui import Display, FontImage, Form, Image, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::miscellaneous-features-java-028[]
    hi = Form("Capture", BorderLayout())
    hi.setToolbar(Toolbar())
    s = UIManager.getInstance().getComponentStyle("Title")
    icon = FontImage.createMaterial(FontImage.MATERIAL_CAMERA, s)

    iv = ImageViewer(icon)

    def onCommand(ev):
        def onPicked(e):
            if e is not None and e.getSource() is not None:
                try:
                    m = iv.getImageList()
                    img = Image.createImage(e.getSource())
                    if m is None:
                        m = DefaultListModel(img)
                        iv.setImageList(m)
                        iv.setImage(img)
                    else:
                        m.addItem(img)
                    m.setSelectedIndex(m.getSize() - 1)
                except OSError as err:
                    Log.e(err)

        Display.getInstance().openGallery(onPicked, Display.GALLERY_IMAGE)

    hi.getToolbar().addCommandToRightBar("", icon, onCommand)

    hi.add(BorderLayout.CENTER, iv)
    # end::miscellaneous-features-java-028[]
