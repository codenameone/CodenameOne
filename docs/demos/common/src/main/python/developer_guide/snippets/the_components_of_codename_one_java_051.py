# Python twin of the-components-of-codename-one-java-051.
from java.com.codename1.ui import Image


def snippet():
    # tag::the-components-of-codename-one-java-051[]
    def createListEntry(name, date, cover):
        entry = {}
        entry["Line1"] = name
        entry["Line2"] = date
        entry["icon"] = cover
        return entry
    # end::the-components-of-codename-one-java-051[]
