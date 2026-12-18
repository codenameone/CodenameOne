# Python twin of the-edt-event-dispatch-thread-java-020.
from threading import Thread

from java.com.codename1.ui import Display


def updateUIToLoadingStatus():
    pass


def readAndParseFile():
    pass


def updateUIWithContentOfFile():
    pass


def snippet():
    # tag::the-edt-event-dispatch-thread-java-020[]
    updateUIToLoadingStatus()

    def run():
        readAndParseFile()
        Display.getInstance().callSerially(updateUIWithContentOfFile)
    Thread(target=run).start()
    # end::the-edt-event-dispatch-thread-java-020[]
