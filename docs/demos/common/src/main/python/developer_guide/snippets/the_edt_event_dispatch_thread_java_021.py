# Python twin of the-edt-event-dispatch-thread-java-021.
from java.com.codename1.ui import Display


def updateUIToLoadingStatus():
    pass


def readAndParseFile():
    pass


def updateUIWithContentOfFile():
    pass


def snippet():
    # tag::the-edt-event-dispatch-thread-java-021[]
    updateUIToLoadingStatus()

    def read():
        readAndParseFile()
    Display.getInstance().invokeAndBlock(read)
    updateUIWithContentOfFile()
    # end::the-edt-event-dispatch-thread-java-021[]
