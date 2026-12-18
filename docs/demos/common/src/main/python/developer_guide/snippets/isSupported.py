# Python twin of isSupported (Document-Provider.asciidoc).
from java.com.codename1.documents import DocumentProvider


def snippet(showSetting):
    # tag::isSupported[]
    if DocumentProvider.isSupported():
        showSetting("Show my documents in Files")
    # end::isSupported[]
