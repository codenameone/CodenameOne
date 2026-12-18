# Python twin of the-edt-event-dispatch-thread-java-012.
from java.com.codename1.ui import Dialog


def snippet():
    # tag::the-edt-event-dispatch-thread-java-012[]
    def actionPerformed(ev):
        # will return true if the user clicks "OK"
        if not Dialog.show("Question", "How Are You", "OK", "Not OK"):
            # ask what went wrong
            pass
    # end::the-edt-event-dispatch-thread-java-012[]
