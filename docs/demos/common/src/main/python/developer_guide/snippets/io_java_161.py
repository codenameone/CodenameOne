# Python twin of io-java-161.
from java.com.codename1.io import Storage


def snippet(contact):
    # tag::io-java-161[]
    Storage.getInstance().writeObject("MyContact", contact)

    readContact = Storage.getInstance().readObject("MyContact")
    # end::io-java-161[]
