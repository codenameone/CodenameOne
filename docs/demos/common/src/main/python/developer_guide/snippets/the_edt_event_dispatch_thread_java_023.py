# Python twin of the-edt-event-dispatch-thread-java-023.


def performEventCallbacks():
    pass


def performCallSeriallyCalls():
    pass


def drawGraphicsAndAnimations():
    pass


def sleepUntilNextEDTCycle():
    pass


def snippet():
    codenameOneRunning = True
    # tag::the-edt-event-dispatch-thread-java-023[]
    while codenameOneRunning:
        performEventCallbacks()
        performCallSeriallyCalls()
        drawGraphicsAndAnimations()
        sleepUntilNextEDTCycle()
    # end::the-edt-event-dispatch-thread-java-023[]
