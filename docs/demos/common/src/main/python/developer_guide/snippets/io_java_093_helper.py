# Python twin of io-java-093-helper.
from java.com.codename1.io import Log, Storage, Util
from java.com.codename1.ui import Button, Dialog, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::io-java-093-helper[]
    def createFileEntry(hi, file):
        fileField = Label(file)
        delete = Button()
        view = Button()
        FontImage.setMaterialIcon(delete, FontImage.MATERIAL_DELETE)
        FontImage.setMaterialIcon(view, FontImage.MATERIAL_OPEN_IN_NEW)
        content = BorderLayout.center(fileField)
        size = Storage.getInstance().entrySize(file)
        content.add(BorderLayout.EAST, BoxLayout.encloseX(Label(str(size) + "bytes"), delete, view))

        def onDelete(e):
            Storage.getInstance().deleteStorageFile(file)
            content.setY(hi.getWidth())
            hi.getContentPane().animateUnlayoutAndWait(150, 255)
            hi.removeComponent(content)
            hi.getContentPane().animateLayout(150)

        delete.addActionListener(onDelete)

        def onView(e):
            try:
                with Storage.getInstance().createInputStream(file) as stream:
                    s = Util.readToString(stream, "UTF-8")
                    Dialog.show(file, s, "OK", None)
            except Exception as err:
                Log.e(err)

        view.addActionListener(onView)
        hi.add(content)
    # end::io-java-093-helper[]
