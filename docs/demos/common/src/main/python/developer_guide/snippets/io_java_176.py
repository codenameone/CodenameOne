# Python twin of io-java-176.
from java.com.codename1.ui import TextArea


def snippet(iui, myContact):
    # tag::io-java-176[]
    iui.setTextFieldConstraint(myContact.email, TextArea.ANY)
    # end::io-java-176[]
