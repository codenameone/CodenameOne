# Python twin of graphics-java-032.
from java.com.codename1.ui import Display, Font, FontImage, Form


def snippet():
    # tag::graphics-java-032[]
    hi = Form("Icon Font")
    materialFont = FontImage.getMaterialDesignFont()
    w: int = Display.getInstance().getDisplayWidth()
    fntImage = FontImage.createFixed("\ue161", materialFont, 0xff0000, w, w)
    hi.add(fntImage)
    hi.show()
    # end::graphics-java-032[]
