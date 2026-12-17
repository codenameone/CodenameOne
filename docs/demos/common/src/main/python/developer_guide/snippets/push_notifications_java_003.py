# Python twin of push-notifications-java-003.
from java.com.codename1.io import Log
from java.com.codename1.push import PushClient, PushRegistrationSink


def snippet(companyTransport, listener):
    # tag::push-notifications-java-003[]
    # companyTransport is supplied by the native CN1Lib.
    # listener is the application's normal, non-null PushListener.
    class _Sink(PushRegistrationSink):
        def registered(self, value):
            Log.p("Send the subscription to the company server")

        def unregistered(self, value):
            Log.p("Remove the subscription from the company server")

    client = (PushClient.builder("private-app-id")
            .transport(companyTransport)
            .registrationSink(_Sink())
            .listener(listener)
            .build())
    # end::push-notifications-java-003[]
    return client
