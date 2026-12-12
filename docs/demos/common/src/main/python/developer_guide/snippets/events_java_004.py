# Python twin of events-java-004.
from java.com.codename1.ui import Display


def snippet():
    # tag::events-java-004[]
    def edtError(e):
        e.consume()
        err = e.getSource()
        # null
    Display.getInstance().addEdtErrorHandler(edtError)
    # end::events-java-004[]
