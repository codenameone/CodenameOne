# Python twin of the-components-of-codename-one-java-134.
from java.com.codename1.components import ToastBar
from java.com.codename1.ui import Button, FontImage, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-134[]
    hi = Form("Undo", BoxLayout.y())
    add = Button("Add")

    def onAdd(e):
        l = Label("Added this")
        hi.add(l)
        hi.revalidate()

        def onUndo(ee):
            l.remove()
            hi.revalidate()
        ToastBar.showMessage("Added, click here to undo...", FontImage.MATERIAL_UNDO, onUndo)
    add.addActionListener(onAdd)
    hi.add(add)
    hi.show()
    # end::the-components-of-codename-one-java-134[]
