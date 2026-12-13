# Python twin of wearables-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.wearable import WearableConnection, WearableMessage


def snippet(stepCount):
    # tag::wearables-java-002[]
    # On the phone: publish the value the watch should show whenever it next wakes.
    WearableConnection.putData(WearableMessage("/steps")
            .put("count", stepCount)
            .put("goalReached", stepCount >= 10000))
    # end::wearables-java-002[]
