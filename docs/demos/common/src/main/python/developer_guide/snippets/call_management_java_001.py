# Python twin of call-management-java-001.
from java.com.codename1.call.session import CallActionAdapter, CallConfiguration, Calls


class _Signalling:
    # stands in for the application's own call signalling
    def accept(self, callId):
        pass

    def hangUp(self, callId):
        pass


class _Media:
    # stands in for the application's own media engine
    def start(self, callId):
        pass

    def stop(self):
        pass

    def stopEverything(self):
        pass


def snippet(signalling=_Signalling(), media=_Media()):
    # tag::call-management-java-001[]
    if not Calls.isSupported():
        return None                        # fall back to an in-app call screen
    Calls.configure(CallConfiguration().displayName("Acme Talk"))

    class _Listener(CallActionAdapter):
        def answerRequested(self, callId, action):
            signalling.accept(callId)

        def endRequested(self, callId, action):
            signalling.hangUp(callId)
            media.stop()

        def audioSessionActivated(self, session):
            media.start(session.getCallId())   # here, NOT in answerRequested

        def audioSessionDeactivated(self, callId):
            media.stop()

        def providerReset(self):
            media.stopEverything()             # every call is gone

    Calls.addActionListener(_Listener())
    # end::call-management-java-001[]
    return None
