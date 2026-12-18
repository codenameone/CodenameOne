# Python twin of events-java-003.
from java.com.codename1.ui import Display


def snippet():
    # tag::events-java-003[]
    def edtError(e):
        err = e.getSource()
        # null
    Display.getInstance().addEdtErrorHandler(edtError)
    # end::events-java-003[]
