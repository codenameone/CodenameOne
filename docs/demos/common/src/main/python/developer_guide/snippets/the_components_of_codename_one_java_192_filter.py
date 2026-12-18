# Python twin of the-components-of-codename-one-java-192-filter.
from java.com.codename1.components import MultiButton


def snippet():
    # tag::the-components-of-codename-one-java-192-filter[]
    currentSearch = None

    def filterContacts(hi, text):
        if text is None or len(text) == 0:
            # clear search
            for cmp in hi.getContentPane():
                cmp.setHidden(False)
                cmp.setVisible(True)
            hi.getContentPane().animateLayout(150)
            return
        text = text.lower()
        for cmp in hi.getContentPane():
            if not isinstance(cmp, MultiButton):
                # the loading indicator is still there until the contacts arrive
                continue
            mb = cmp
            line1 = mb.getTextLine1()
            line2 = mb.getTextLine2()
            show = (line1 is not None and line1.lower().find(text) > -1) or \
                (line2 is not None and line2.lower().find(text) > -1)
            mb.setHidden(not show)
            mb.setVisible(show)
        hi.getContentPane().animateLayout(150)
    # end::the-components-of-codename-one-java-192-filter[]
