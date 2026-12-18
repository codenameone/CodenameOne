# Python twin of wearables-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.wearable import WearableConnection, WearableMessage


def snippet(beginWorkout):
    # tag::wearables-java-005[]
    # Answer the watch. Reply quickly and do slow work afterwards -- the sender is waiting.
    def on_message(message, expectsReply):
        if message.getPath() == "/workout/start":
            return WearableMessage("/workout/start").put("id", beginWorkout())
        return None

    WearableConnection.addMessageListener(on_message)
    # end::wearables-java-005[]
