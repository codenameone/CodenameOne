# Python twin of the-components-of-codename-one-java-169.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import ListModel, MultiList


class Entries(ListModel):
    # the model of the-components-of-codename-one-java-168, elided to its size and rows
    def __init__(self):
        super().__init__()

    def getItemAt(self, index):
        return {"title": "Entry " + str(index), "year": ""}

    def getSize(self):
        return 1000000

    def getSelectedIndex(self):
        return 0

    def setSelectedIndex(self, index):
        pass

    def addDataChangedListener(self, l):
        pass

    def removeDataChangedListener(self, l):
        pass

    def addSelectionListener(self, l):
        pass

    def removeSelectionListener(self, l):
        pass

    def addItem(self, item):
        pass

    def removeItem(self, index):
        pass


def snippet():
    # tag::the-components-of-codename-one-java-169[]
    ml = MultiList(Entries())
    hi = Form("Million Entries", BorderLayout())
    hi.add(BorderLayout.CENTER, ml)
    hi.show()
    # end::the-components-of-codename-one-java-169[]
