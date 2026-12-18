# Python twin of the-components-of-codename-one-java-083.
from java.com.codename1.components import MediaPlayer
from java.com.codename1.io import Log
from java.com.codename1.media import MediaManager
from java.com.codename1.ui import Display, FontImage, Form, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-083[]
    hi = Form("MediaPlayer", BorderLayout())
    hi.setToolbar(Toolbar())
    s = UIManager.getInstance().getComponentStyle("Title")
    icon = FontImage.createMaterial(FontImage.MATERIAL_VIDEO_LIBRARY, s)

    def onCommand(evt):
        def onGallery(e):
            if e is not None and e.getSource() is not None:
                file = str(e.getSource())
                try:
                    video = MediaManager.createMedia(file, True)
                    hi.removeAll()
                    hi.add(BorderLayout.CENTER, MediaPlayer(video))
                    hi.revalidate()
                except OSError as err:
                    Log.e(err)
        Display.getInstance().openGallery(onGallery, Display.GALLERY_VIDEO)

    hi.getToolbar().addCommandToRightBar("", icon, onCommand)
    hi.show()
    # end::the-components-of-codename-one-java-083[]
