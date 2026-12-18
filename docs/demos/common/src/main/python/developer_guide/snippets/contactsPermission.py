# Python twin of contactsPermission (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import InfiniteProgress, MultiButton
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::contactsPermission[]
    f = Form("Contacts", BoxLayout.y())
    f.add(InfiniteProgress())

    def loadContacts():
        ct = Display.getInstance().getAllContacts(True, True, False, True, True, False)

        def showContacts():
            f.removeAll()
            for c in ct:
                mb = MultiButton(c.getDisplayName())
                mb.setTextLine2(c.getPrimaryPhoneNumber())
                f.add(mb)
            f.revalidate()

        Display.getInstance().callSerially(showContacts)

    Display.getInstance().invokeAndBlock(loadContacts)

    f.show()
    # end::contactsPermission[]
