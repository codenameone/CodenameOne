# Python twin of the-edt-event-dispatch-thread-java-015.
from java.com.codename1.ui import Display, Label


def methodThatTakesALongTime():
    return ""


def snippet():
    resultLabel = Label()
    # tag::the-edt-event-dispatch-thread-java-015[]
    # this code is executing in a separate thread
    res = methodThatTakesALongTime()
    Display.getInstance().callSerially(lambda: resultLabel.setText(res))
    # end::the-edt-event-dispatch-thread-java-015[]
