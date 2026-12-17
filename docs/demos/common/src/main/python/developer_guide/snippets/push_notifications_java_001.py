# Python twin of push-notifications-java-001.
from java.com.codename1.io import Log
from java.com.codename1.push import PushClient, PushListener


def snippet():
    # tag::push-notifications-java-001[]
    class _Listener(PushListener):
        def onRegistration(self, subscription):
            Log.p("Push ready on " + str(subscription.getTransportId()))

        def onMessage(self, message):
            if message.getDeepLink() is not None:
                Log.p("Route to " + str(message.getDeepLink()))

        def onError(self, error):
            Log.p(str(error.getCode()) + ": " + str(error.getMessage()))

    class PushSetup:
        def __init__(self):
            self.push = None

        def init(self, context):
            self.push = (PushClient.builder("cn1_push_application_key")
                    .listener(_Listener())
                    .build())

        def start(self):
            self.push.register()

        def stop(self):
            # Keep the subscription and listener active while the app is paused.
            pass

        def disableNotifications(self):
            # Use only for an explicit user opt-out.
            self.push.unregister()

    # end::push-notifications-java-001[]
    return PushSetup()
