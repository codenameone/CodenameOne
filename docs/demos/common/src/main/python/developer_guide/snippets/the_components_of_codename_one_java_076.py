# Python twin of the-components-of-codename-one-java-076.
from java.com.codename1.components import ShareButton
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.ui import Form, Image
from java.com.codename1.ui.util import ImageIO


def snippet():
    # tag::the-components-of-codename-one-java-076[]
    hi = Form("ShareButton")
    sb = ShareButton()
    sb.setText("Share Screenshot")
    hi.add(sb)

    screenshot = Image.createImage(hi.getWidth(), hi.getHeight())
    hi.revalidate()
    hi.setVisible(True)
    hi.paintComponent(screenshot.getGraphics(), True)

    imageFile = FileSystemStorage.getInstance().getAppHomePath() + "screenshot.png"
    try:
        with FileSystemStorage.getInstance().openOutputStream(imageFile) as os:
            ImageIO.getImageIO().save(screenshot, os, ImageIO.FORMAT_PNG, 1)
    except OSError as err:
        Log.e(err)
    sb.setImageToShare(imageFile, "image/png")
    # end::the-components-of-codename-one-java-076[]
