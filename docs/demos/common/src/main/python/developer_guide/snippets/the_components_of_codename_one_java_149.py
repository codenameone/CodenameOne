# Python twin of the-components-of-codename-one-java-149.
from java.com.codename1.ui import TextField


def snippet():
    # tag::the-components-of-codename-one-java-149[]
    sendTextField = TextField()
    goTextField = TextField()
    searchTextField = TextField()

    searchTextField.putClientProperty("searchField", True)
    sendTextField.putClientProperty("sendButton", True)
    goTextField.putClientProperty("goButton", True)
    # end::the-components-of-codename-one-java-149[]
