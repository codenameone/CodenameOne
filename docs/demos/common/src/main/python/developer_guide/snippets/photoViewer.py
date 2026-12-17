# Python twin of photoViewer (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import EncodedImage
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.vr import Media360View


def snippet(f):
    # tag::photoViewer[]
    pano = Media360View()
    pano.setImage(EncodedImage.create("/panorama.jpg"))
    f.add(BorderLayout.CENTER, pano)
    # end::photoViewer[]
