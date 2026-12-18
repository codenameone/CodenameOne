# Python twin of call-management-java-004.
from java.com.codename1.call.voip import VoipPush, VoipPushListener


class _History:
    # stands in for the application's own call history
    def addMissed(self, handle):
        pass


class _Signalling:
    # stands in for the application's own signalling
    def attach(self, callId, data):
        pass

    def registerVoip(self, token):
        pass


def snippet(history=_History(), signalling=_Signalling()):
    # tag::call-management-java-004[]
    class _Listener(VoipPushListener):
        def callReceived(self, call):
            if call.isStale():
                history.addMissed(call.getHandle())   # it is already over
                return
            # The phone is ALREADY ringing. Attach media and wait for the
            # ordinary answerRequested; do not report the call again.
            signalling.attach(call.getSession().getCallId(), call.getData())

        def tokenChanged(self, token):
            signalling.registerVoip(token)

    VoipPush.setListener(_Listener())
    VoipPush.register()
    # end::call-management-java-004[]
    return None
