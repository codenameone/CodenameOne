# Python twin of wearables-java-003.
from java.com.codename1.wearable import WearableConnection, WearableDataListener


def snippet(stepsLabel):
    # tag::wearables-java-003[]
    # On the watch: react to it. Register from init(), not from a form -- a value that
    # arrived while the app was starting is replayed only to listeners that exist by then.
    class _Listener(WearableDataListener):
        def dataChanged(self, data):
            stepsLabel.setText(str(data.getInt("count", 0)))

        def dataRemoved(self, path):
            stepsLabel.setText("--")

    WearableConnection.addDataListener(_Listener())
    # end::wearables-java-003[]
    return None
