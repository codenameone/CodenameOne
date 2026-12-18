# Python twin of the-edt-event-dispatch-thread-java-016.
from java.com.codename1.ui import Dialog, Display


def methodThatTakesALongTime():
    return ""


def otherMethod():
    pass


def snippet():
    globalFlag = False
    # tag::the-edt-event-dispatch-thread-java-016[]
    # this code is executing in a separate thread
    methodThatTakesALongTime()

    def ask():
        nonlocal globalFlag
        # this occurs on the EDT so I can make changes to UI components
        globalFlag = Dialog.show("Are You Sure?", "Do you want to continue?", "Continue", "Stop")
    Display.getInstance().callSeriallyAndWait(ask)
    # this code is executing the separate thread
    # global flag was already set by the call above
    if not globalFlag:
        return
    otherMethod()
    # end::the-edt-event-dispatch-thread-java-016[]
