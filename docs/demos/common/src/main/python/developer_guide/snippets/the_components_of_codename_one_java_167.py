# Python twin of the-components-of-codename-one-java-167.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel, MultiList


def createListEntry(name, date):
    entry = {}
    entry["Line1"] = name
    entry["Line2"] = date
    return entry


def snippet():
    # tag::the-components-of-codename-one-java-167[]
    hi = Form("MultiList", BorderLayout())

    data = []

    data.append(createListEntry("A Game of Thrones", "1996"))
    data.append(createListEntry("A Clash Of Kings", "1998"))
    data.append(createListEntry("A Storm Of Swords", "2000"))
    data.append(createListEntry("A Feast For Crows", "2005"))
    data.append(createListEntry("A Dance With Dragons", "2011"))
    data.append(createListEntry("The Winds of Winter", "2016 (please, please, please)"))
    data.append(createListEntry("A Dream of Spring", "Ugh"))

    model = DefaultListModel(data)
    ml = MultiList(model)
    hi.add(BorderLayout.CENTER, ml)
    hi.show()
    # end::the-components-of-codename-one-java-167[]
