# Python twin of call-management-java-003 (Call-Management.asciidoc).
from java.com.codename1.call import CallHandle, CallId
from java.com.codename1.call.session import Calls


def snippet(signalling):
    # tag::call-management-java-003[]
    callId = CallId.random()

    def on_result(session, err):
        if err is not None:
            return
        session.reportStartedConnecting()  # we are ringing them
        signalling.place(callId, "+14155551212")
        # ... and once the far end picks up:
        session.reportConnected()  # starts the duration

    Calls.reportOutgoing(callId, CallHandle.phone("+14155551212"), "Ada", False).onResult(on_result)
    # end::call-management-java-003[]
