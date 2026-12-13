# Python twin of index-java-001.
from java.com.codename1.system import Lifecycle
from java.com.codename1.ui import Button, Dialog, FontImage, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::index-java-001[]
    class HelloWorld(Lifecycle):
        def runApp(self):
            hi = Form("Hi World", BoxLayout.y())
            helloButton = Button("Hello World")
            hi.add(helloButton)
            helloButton.addActionListener(lambda e: self.hello())
            hi.getToolbar().addMaterialCommandToSideMenu("Hello Command",
                    FontImage.MATERIAL_CHECK, 4, lambda e: self.hello())
            hi.show()

        def hello(self):
            Dialog.show("Hello Codename One", "Welcome to Codename One", "OK", None)

    # end::index-java-001[]
    return HelloWorld
