# Python twin of graphics-java-033.
from java.com.codename1.ui import Button, Display, Font, FontImage, Form


def snippet():
    # tag::graphics-java-033[]
    hi = Form("Icon Font")
    materialFont = FontImage.getMaterialDesignFont()
    size: int = Display.getInstance().convertToPixels(6, True)
    materialFont = materialFont.derive(size, Font.STYLE_PLAIN)
    myButton = Button("Save")
    myButton.setIcon(FontImage.create("\ue161", myButton.getUnselectedStyle(), materialFont))
    hi.add(myButton)
    hi.show()
    # end::graphics-java-033[]
