# Python twin of the-components-of-codename-one-java-189.
from java.com.codename1.components import ImageViewer
from java.com.codename1.io import Storage, Util
from java.com.codename1.ui import EncodedImage, FontImage, Form
from java.com.codename1.ui.events import DataChangedListener, SelectionListener
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import ListModel
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import EventDispatcher
from java.java.io import IOException


def snippet():
    # tag::the-components-of-codename-one-java-189[]
    class ImageList(ListModel):
        def __init__(self, placeholder):
            super().__init__()
            self.placeholder = placeholder
            self.selection = 0
            self.selectionListeners = []
            self.listeners = EventDispatcher()
            self.imageURLs = [
                "https://awoiaf.westeros.org/images/thumb/9/93/AGameOfThrones.jpg/300px-AGameOfThrones.jpg",
                "https://awoiaf.westeros.org/images/thumb/3/39/AClashOfKings.jpg/300px-AClashOfKings.jpg",
                "https://awoiaf.westeros.org/images/thumb/2/24/AStormOfSwords.jpg/300px-AStormOfSwords.jpg",
                "https://awoiaf.westeros.org/images/thumb/a/a3/AFeastForCrows.jpg/300px-AFeastForCrows.jpg",
                "https://awoiaf.westeros.org/images/7/79/ADanceWithDragons.jpg",
            ]
            self.images = [None] * len(self.imageURLs)

        def getItemAt(self, index):
            if self.images[index] is None:
                self.images[index] = self.placeholder
                name = "list" + str(index)

                def loaded(e):
                    try:
                        stream = Storage.getInstance().createInputStream(name)
                        try:
                            # EncodedImage.create reads the stream but does not close it
                            self.images[index] = EncodedImage.create(stream)
                        finally:
                            stream.close()
                        self.listeners.fireDataChangeEvent(index, DataChangedListener.CHANGED)
                    except IOException as err:
                        err.printStackTrace()

                Util.downloadUrlToStorageInBackground(self.imageURLs[index], name, loaded)
            return self.images[index]

        def getSize(self):
            return len(self.imageURLs)

        def getSelectedIndex(self):
            return self.selection

        def setSelectedIndex(self, index):
            old = self.selection
            self.selection = index
            # ImageViewer swaps the displayed image from this event
            for l in self.selectionListeners:
                l.selectionChanged(old, index)

        def addDataChangedListener(self, l):
            self.listeners.addListener(l)

        def removeDataChangedListener(self, l):
            self.listeners.removeListener(l)

        def addSelectionListener(self, l):
            self.selectionListeners.append(l)

        def removeSelectionListener(self, l):
            self.selectionListeners.remove(l)

        def addItem(self, item):
            pass

        def removeItem(self, index):
            pass

    hi = Form("ImageViewer", BorderLayout())
    s = UIManager.getInstance().getComponentStyle("Label")
    placeholder = EncodedImage.createFromImage(
        FontImage.createMaterial(FontImage.MATERIAL_SYNC, s).scaled(300, 300), False)
    imodel = ImageList(placeholder)

    iv = ImageViewer(imodel.getItemAt(0))
    iv.setImageList(imodel)
    hi.add(BorderLayout.CENTER, iv)
    hi.show()
    # end::the-components-of-codename-one-java-189[]
