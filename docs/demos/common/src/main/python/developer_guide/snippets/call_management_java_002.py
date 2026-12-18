# Python twin of call-management-java-002 (Call-Management.asciidoc).
from java.com.codename1.call import CallHandle, CallId
from java.com.codename1.call.session import Calls


def snippet(signalling, theirNumber):
    # tag::call-management-java-002[]
    callId = CallId.random()  # the id both ends will use

    def on_result(session, err):
        if err is not None:
            # The system refused to ring: an emergency call, another
            # app's call, or Do Not Disturb. Tell the caller.
            return
        signalling.invite(callId, theirNumber)

    Calls.reportIncoming(callId, CallHandle.phone(theirNumber), "Ada Lovelace", False).onResult(on_result)
    # end::call-management-java-002[]
