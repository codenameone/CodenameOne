# Python twin of graphics-java-035.
from java.com.codename1.ui import Button, FontImage, Form


def snippet():
    # tag::graphics-java-035[]
    hi = Form("Icon Font")
    myButton = Button("Save")
    FontImage.setMaterialIcon(myButton, FontImage.MATERIAL_SAVE)
    hi.add(myButton)
    # end::graphics-java-035[]
