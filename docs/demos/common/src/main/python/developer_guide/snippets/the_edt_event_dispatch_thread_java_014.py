# Python twin of the-edt-event-dispatch-thread-java-014.
from java.com.codename1.ui import Display, Label


def methodThatTakesALongTime():
    return ""


def snippet():
    resultLabel = Label()
    # tag::the-edt-event-dispatch-thread-java-014[]
    # this code is executing in a separate thread
    res = methodThatTakesALongTime()

    def update():
        # this occurs on the EDT so I can make changes to UI components
        resultLabel.setText(res)
    Display.getInstance().callSerially(update)
    # end::the-edt-event-dispatch-thread-java-014[]
