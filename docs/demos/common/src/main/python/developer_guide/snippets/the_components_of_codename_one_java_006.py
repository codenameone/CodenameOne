# Python twin of the-components-of-codename-one-java-006.
from java.com.codename1.ui import Dialog


def snippet():
    # tag::the-components-of-codename-one-java-006[]
    if Dialog.show("Click Yes Or No", "Select one", "Yes", "No"):
        pass  # user clicked yes
    else:
        pass  # user clicked no
    # end::the-components-of-codename-one-java-006[]
