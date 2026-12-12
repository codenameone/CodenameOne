# Python twin of io-java-170.
from java.com.codename1.properties import UiBinding


def snippet(myContact, myNameTextField):
    # tag::io-java-170[]
    uib = UiBinding()
    uib.bind(myContact.name, myNameTextField)
    # end::io-java-170[]
