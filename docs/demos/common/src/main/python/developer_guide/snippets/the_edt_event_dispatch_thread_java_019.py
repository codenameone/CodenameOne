# Python twin of the-edt-event-dispatch-thread-java-019.
from threading import Thread


def updateUIToLoadingStatus():
    pass


def readAndParseFile():
    pass


def updateUIWithContentOfFile():
    pass


def snippet():
    # tag::the-edt-event-dispatch-thread-java-019[]
    updateUIToLoadingStatus()

    def run():
        readAndParseFile()
        updateUIWithContentOfFile()
    Thread(target=run).start()
    # end::the-edt-event-dispatch-thread-java-019[]
