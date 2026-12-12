# Python twin of firestore-basics.
from java.com.codename1.cloud.firebase import FirebaseAuthTokenProvider, Firestore, Query, WriteBatch
from java.com.codename1.io import Log


def snippet():
    # tag::firestore-basics[]
    db = Firestore("my-project")
    db.setTokenProvider(FirebaseAuthTokenProvider())

    city = {"name": "San Francisco", "state": "CA", "population": 870000}
    db.set("cities/SF", city)

    def on_docs(docs):
        for d in docs:
            Log.p(str(d.getId()) + ": " + str(d.get("population")))

    (db.runQuery(Query.collection("cities")
                 .where("state", "==", "CA")
                 .orderBy("population", False)
                 .limit(10))
       .ready(on_docs))

    change = {"population": 880000}
    db.commit(WriteBatch()
              .update("cities/SF", change)
              .delete("cities/OLD"))
    # end::firestore-basics[]
