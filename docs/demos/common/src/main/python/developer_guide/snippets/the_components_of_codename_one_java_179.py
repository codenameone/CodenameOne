# Python twin of the-components-of-codename-one-java-179.
from java.com.codename1.ui import Display, Image
from java.com.codename1.ui.list import MultiList


def snippet():
    myMultiList = MultiList()
    # tag::the-components-of-codename-one-java-179[]
    proto = {}
    proto["Line1"] = "WWWWWWWWWWWWWWWWWWWW"
    proto["Line2"] = "WWWWWWWWWWWWWWWWWWWW"
    mm5 = Display.getInstance().convertToPixels(5, True)
    proto["icon"] = Image.createImage(mm5, mm5)
    myMultiList.setRenderingPrototype(proto)
    # end::the-components-of-codename-one-java-179[]
