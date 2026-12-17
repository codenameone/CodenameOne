# Python twin of the-components-of-codename-one-java-180.
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import ComboBox, Form
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.list import GenericListCellRenderer


def createListEntry(name, date):
    entry = {}
    entry["Line1"] = name
    entry["Line2"] = date
    return entry


def snippet():
    # tag::the-components-of-codename-one-java-180[]
    hi = Form("ComboBox", BoxLayout(BoxLayout.Y_AXIS))
    combo = ComboBox(
        createListEntry("A Game of Thrones", "1996"),
        createListEntry("A Clash Of Kings", "1998"),
        createListEntry("A Storm Of Swords", "2000"),
        createListEntry("A Feast For Crows", "2005"),
        createListEntry("A Dance With Dragons", "2011"),
        createListEntry("The Winds of Winter", "2016 (please, please, please)"),
        createListEntry("A Dream of Spring", "Ugh"))

    combo.setRenderer(GenericListCellRenderer(MultiButton(), MultiButton()))
    hi.add(combo)
    hi.show()
    # end::the-components-of-codename-one-java-180[]
