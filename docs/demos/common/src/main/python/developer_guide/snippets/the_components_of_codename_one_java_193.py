# Python twin of the-components-of-codename-one-java-193.
from java.com.codename1.ui import Label, Toolbar


def snippet():
    toolbar = Toolbar()
    myComponent = Label()
    # tag::the-components-of-codename-one-java-193[]
    toolbar.setComponentToSideMenuSouth(myComponent)
    # end::the-components-of-codename-one-java-193[]
