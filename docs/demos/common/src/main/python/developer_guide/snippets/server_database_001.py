# Python twin of server-database-001.
from java.com.codename1.db import PostgresDatabase
from java.com.codename1.io import Log, Preferences
from java.com.codename1.ui import CN


def snippet():
    # tag::server-database-001[]
    password = Preferences.get("dbPassword", "")

    def loadInventory():
        try:
            db = PostgresDatabase("db.example.com", 5432, "inventory",
                    "app", password)
            try:
                c = db.executeQuery(
                        "SELECT id, name FROM item WHERE price < ?", 10.0)
                while c.next():
                    r = c.getRow()
                    Log.p(str(r.getLong(0)) + " " + r.getString(1))
                c.close()
            finally:
                db.close()
        except Exception as err:
            Log.e(err)

    CN.startThread(loadInventory, "inventory").start()
    # end::server-database-001[]
