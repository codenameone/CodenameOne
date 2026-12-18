# Python twin of firestore-listen.
from java.com.codename1.cloud.firebase import (Firestore, FirebaseAuthTokenProvider,
                                              Query, SnapshotListener)
from java.com.codename1.io import Log


# tag::firestore-listen[]
class _MessageListener(SnapshotListener):
    def onSnapshot(self, snap):
        for added in snap.getAdded():
            Log.p("New message: " + str(added.get("text")))

    def onError(self, error):
        Log.p("Listener retrying: " + str(error))


def watch_messages():
    db = Firestore("my-project")
    db.setTokenProvider(FirebaseAuthTokenProvider())
    return db.addSnapshotListener(Query.collection("messages"), _MessageListener())


def close_messages(reg):
    # Later, when the screen closes:
    reg.remove()
# end::firestore-listen[]
