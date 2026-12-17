# Python twin of the-components-of-codename-one-java-060.
from java.com.codename1.ui import CheckBox, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import GenericListCellRenderer


def createGenericRendererContainer():
    name = Label()
    name.setFocusable(True)
    name.setName("Name")
    surname = Label()
    surname.setFocusable(True)
    surname.setName("Surname")
    selected = CheckBox()
    selected.setName("Selected")
    selected.setFocusable(True)
    c = BorderLayout.center(name).add(BorderLayout.SOUTH, surname).add(BorderLayout.WEST, selected)
    c.setUIID("ListRenderer")
    return c


def snippet(list):
    # tag::the-components-of-codename-one-java-060[]
    list.setRenderer(GenericListCellRenderer(createGenericRendererContainer(), createGenericRendererContainer()))
    # end::the-components-of-codename-one-java-060[]
