# Python twin of the-components-of-codename-one-java-085.
from java.com.codename1.components import ImageViewer
from java.com.codename1.ui import Form, Image
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel


def snippet():
    # tag::the-components-of-codename-one-java-085[]
    hi = Form("ImageViewer", BorderLayout())

    red = Image.createImage(100, 100, 0xffff0000)
    green = Image.createImage(100, 100, 0xff00ff00)
    blue = Image.createImage(100, 100, 0xff0000ff)
    gray = Image.createImage(100, 100, 0xffcccccc)

    iv = ImageViewer(red)
    iv.setImageList(DefaultListModel(red, green, blue, gray))
    hi.add(BorderLayout.CENTER, iv)
    # end::the-components-of-codename-one-java-085[]
