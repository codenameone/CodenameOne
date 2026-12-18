# Python twin of picture-in-picture (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.media import PictureInPicture


def snippet():
    # tag::picture-in-picture[]
    if PictureInPicture.isSupported():
        def on_active(active):
            Log.p("Hide the player controls: " + str(active))
        PictureInPicture.addListener(on_active)
        PictureInPicture.enter(16, 9)
    # end::picture-in-picture[]
