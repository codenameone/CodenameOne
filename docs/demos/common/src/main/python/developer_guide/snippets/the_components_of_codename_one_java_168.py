# Python twin of the-components-of-codename-one-java-168.
from java.com.codename1.ui.events import DataChangedListener, SelectionListener
from java.com.codename1.ui.list import ListModel


def createListEntry(title, year):
    # one row of the list: the title and the year
    return {"title": title, "year": year}


# tag::the-components-of-codename-one-java-168[]
class GRMMModel(ListModel):
    def __init__(self):
        super().__init__()
        self.selection = 0
        self.selectionListeners = []

    def getItemAt(self, index):
        idx = index % 7
        if idx == 0:
            return createListEntry("A Game of Thrones " + str(index), "1996")
        if idx == 1:
            return createListEntry("A Clash Of Kings " + str(index), "1998")
        if idx == 2:
            return createListEntry("A Storm Of Swords " + str(index), "2000")
        if idx == 3:
            return createListEntry("A Feast For Crows " + str(index), "2005")
        if idx == 4:
            return createListEntry("A Dance With Dragons " + str(index), "2011")
        if idx == 5:
            return createListEntry("The Winds of Winter " + str(index), "2016 (please, please, please)")
        return createListEntry("A Dream of Spring " + str(index), "Ugh")

    def getSize(self):
        return 1000000

    def getSelectedIndex(self):
        return self.selection

    def setSelectedIndex(self, index):
        old = self.selection
        self.selection = index
        for l in self.selectionListeners:
            l.selectionChanged(old, index)

    def addDataChangedListener(self, l):
        pass

    def removeDataChangedListener(self, l):
        pass

    def addSelectionListener(self, l):
        self.selectionListeners.append(l)

    def removeSelectionListener(self, l):
        self.selectionListeners.remove(l)

    def addItem(self, item):
        pass

    def removeItem(self, index):
        pass
# end::the-components-of-codename-one-java-168[]
