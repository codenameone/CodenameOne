# Python twin of media-and-audio-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import MediaPlayer
from java.com.codename1.io import Log
from java.com.codename1.media import MediaManager
from java.com.codename1.ui import Display, FontImage, Form, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import Style, UIManager


def snippet():
    # tag::media-and-audio-java-001[]
    hi = Form("MediaPlayer", BorderLayout())
    hi.setToolbar(Toolbar())
    s = UIManager.getInstance().getComponentStyle("Title")
    icon = FontImage.createMaterial(FontImage.MATERIAL_VIDEO_LIBRARY, s)

    def pick(e):
        if e is not None and e.getSource() is not None:
            file = e.getSource()
            try:
                video = MediaManager.createMedia(file, True)
                hi.removeAll()
                hi.add(BorderLayout.CENTER, MediaPlayer(video))
                hi.revalidate()
            except IOError as err:
                Log.e(err)

    hi.getToolbar().addCommandToRightBar("", icon, lambda evt: Display.getInstance().openGallery(pick, Display.GALLERY_VIDEO))
    hi.show()
    # end::media-and-audio-java-001[]
