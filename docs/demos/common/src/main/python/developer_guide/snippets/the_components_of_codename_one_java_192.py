# Python twin of the-components-of-codename-one-java-192.
from java.com.codename1.components import InfiniteProgress, MultiButton
from java.com.codename1.ui import Display, FontImage, Form, Label, Toolbar
from java.com.codename1.ui.layouts import BoxLayout

currentSearch = None


def filterContacts(hi, text):
    # the filter is defined in the-components-of-codename-one-java-192-filter
    pass


def snippet():
    currentSearch = None
    # tag::the-components-of-codename-one-java-192[]
    fiveMM = Display.getInstance().convertToPixels(5)
    # a material icon, so the sample needs no bundled asset
    finalDuke = FontImage.createMaterial(FontImage.MATERIAL_PORTRAIT, "Label", 3.0).scaledWidth(fiveMM)
    Toolbar.setGlobalToolbar(True)
    hi = Form("Search", BoxLayout.y())
    hi.add(InfiniteProgress())

    def loadContacts():
        # this will take a while...
        cnts = Display.getInstance().getAllContacts(True, True, True, True, False, False)

        def updateForm():
            hi.removeAll()
            if cnts is None:
                # the platform has no contacts API, or access was refused
                hi.add(Label("Contacts are unavailable"))
                hi.revalidate()
                return
            for c in cnts:
                m = MultiButton()
                m.setTextLine1(c.getDisplayName())
                m.setTextLine2(c.getPrimaryPhoneNumber())
                pic = c.getPhoto()
                if pic is not None:
                    m.setIcon(pic.fill(finalDuke.getWidth(), finalDuke.getHeight()))
                else:
                    m.setIcon(finalDuke)
                hi.add(m)
            # the query may have been typed while the contacts were loading
            filterContacts(hi, currentSearch)
            hi.revalidate()

        Display.getInstance().callSerially(updateForm)

    Display.getInstance().scheduleBackgroundTask(loadContacts)

    def onSearch(e):
        nonlocal currentSearch
        currentSearch = e.getSource()
        filterContacts(hi, currentSearch)

    hi.getToolbar().addSearchCommand(onSearch, 4)

    hi.show()
    # end::the-components-of-codename-one-java-192[]
