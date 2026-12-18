# Python twin of the-components-of-codename-one-java-090.
from java.com.codename1.ui import Component, FontImage, Form, Label, TextArea, TextField, Toolbar
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-090[]
    Toolbar.setGlobalToolbar(True)
    s = UIManager.getInstance().getComponentStyle("Title")

    hi = Form("Toolbar", BoxLayout(BoxLayout.Y_AXIS))
    searchField = TextField("", "Toolbar Search")  # <1>
    searchField.getHintLabel().setUIID("Title")
    searchField.setUIID("Title")
    searchField.getAllStyles().setAlignment(Component.LEFT)
    hi.getToolbar().setTitleComponent(searchField)
    searchIcon = FontImage.createMaterial(FontImage.MATERIAL_SEARCH, s)

    def onDataChange(i1, i2):  # <2>
        t = searchField.getText()
        if len(t) < 1:
            for cmp in hi.getContentPane():
                cmp.setHidden(False)
                cmp.setVisible(True)
        else:
            needle = t.lower()
            for cmp in hi.getContentPane():
                if isinstance(cmp, Label):
                    val = cmp.getText()
                else:
                    if isinstance(cmp, TextArea):
                        val = cmp.getText()
                    else:
                        val = cmp.getPropertyValue("text")
                show = val is not None and val.lower().find(needle) > -1
                cmp.setHidden(not show)
                cmp.setVisible(show)  # <3>
        hi.getContentPane().animateLayout(250)

    searchField.addDataChangeListener(onDataChange)

    def onSearch(e):
        searchField.startEditingAsync()

    hi.getToolbar().addCommandToRightBar("", searchIcon, onSearch)  # <4>

    (hi.add("A Game of Thrones")
        .add("A Clash Of Kings")
        .add("A Storm Of Swords")
        .add("A Feast For Crows")
        .add("A Dance With Dragons")
        .add("The Winds of Winter")
        .add("A Dream of Spring"))
    hi.show()
    # end::the-components-of-codename-one-java-090[]
