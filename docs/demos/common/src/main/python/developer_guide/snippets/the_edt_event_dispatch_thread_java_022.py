# Python twin of the-edt-event-dispatch-thread-java-022.
from java.com.codename1.ui import Display


def updateUIToLoadingStatus():
    pass


def readAndParseFile():
    pass


def updateUIWithContentOfFile():
    pass


def snippet():
    # tag::the-edt-event-dispatch-thread-java-022[]
    updateUIToLoadingStatus()
    Display.getInstance().invokeAndBlock(lambda: readAndParseFile())
    updateUIWithContentOfFile()
    # end::the-edt-event-dispatch-thread-java-022[]
