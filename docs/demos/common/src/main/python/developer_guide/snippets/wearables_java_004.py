# Python twin of wearables-java-004.
from java.com.codename1.io import Log
from java.com.codename1.wearable import WearableConnection, WearableMessage, WearableReplyHandler


def snippet(showWorkout):
    # tag::wearables-java-004[]
    # Ask the phone something and use the answer. Only works while both apps are awake,
    # so check first and fall back to what you already replicated.
    class _Reply(WearableReplyHandler):
        def replyReceived(self, reply):
            showWorkout(reply.getString("id", None))

        def replyFailed(self, message):
            Log.p("Could not start the workout: " + str(message))

    if WearableConnection.isReachable():
        WearableConnection.sendMessage(WearableMessage("/workout/start"), _Reply())
    # end::wearables-java-004[]
    return None
