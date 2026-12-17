# Python twin of the-components-of-codename-one-java-185.
from java.com.codename1.ui import Display
from java.com.codename1.ui.geom import Rectangle


def handleResult(r):
    pass


def snippet():
    imagePath = "/image.png"
    sourceRect = Rectangle()
    # tag::the-components-of-codename-one-java-185[]
    Display.getInstance().share(
            "Check this out!", imagePath, "image/png", sourceRect,
            lambda result: handleResult(result))
    # end::the-components-of-codename-one-java-185[]
