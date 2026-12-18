# Python twin of graphics-java-034.
from java.com.codename1.ui import Button, FontImage, Form


def snippet():
    # tag::graphics-java-034[]
    hi = Form("Icon Font")
    myButton = Button("Save")
    myButton.setIcon(FontImage.createMaterial(FontImage.MATERIAL_SAVE, myButton.getUnselectedStyle()))
    hi.add(myButton)
    # end::graphics-java-034[]
